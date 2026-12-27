import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as D from '../src/data.js';
import { loadApp } from './app.mjs';
import { fixture } from './fixture.mjs';

const app = loadApp();
const clone = (x) => JSON.parse(JSON.stringify(x));
const inApp = (S) => { app.t.setS(app.t.bkNorm(clone(S))); app.t.ensureW(); return app.t.getS(); };

// Compare every number the connector reports with what the app computes from the same file.
function same(S, label) {
  const A = inApp(S);
  assert.equal(app.t.bkValid(clone(S)), '', label + ': app accepts the file');
  for (const w of A.wallets) {
    assert.equal(D.wbal(S, w.id), app.t.wbal(w.id), label + ': balance ' + w.name);
    assert.equal(D.wheld(S, w.id), app.t.wheld(w.id), label + ': held ' + w.name);
  }
  const sum = D.summary(S);
  assert.equal(sum.available, D.r2(app.t.wsum((w) => !w.frozen)), label + ': available');
  assert.equal(sum.savings, D.r2(app.t.wsum((w) => w.frozen)), label + ': savings');
  const people = D.listPeople(S);
  S.people.forEach((p, i) => assert.equal(people[i].owesUser - people[i].userOwes, D.r2(app.t.bal(p.id)), label + ': debt ' + p.name));
  for (const e of S.exp) assert.equal(D.catOf(S, e), app.t.catOf(A.exp.find((x) => x.id === e.id)), label + ': category ' + e.note);
  const month = new Date().toISOString().slice(0, 7);
  const want = Object.fromEntries(app.t.catTotals((e) => e.date.startsWith(sum.thisMonth.month)).map(([k, v]) => [D.catName(S, k), D.r2(v)]));
  assert.deepEqual(sum.thisMonth.byCategory, want, label + ': month by category ' + month);
}

test('reading matches the app', () => {
  assert.ok(app.t, 'app loaded: ' + app.errors.join('; '));
  same(fixture(), 'fixture');
});

test('every kind of change stays valid, matches the app and survives the app merge', () => {
  const steps = [
    ['expense', (S) => D.addExpense(S, { amount: 55, wallet: 'كاش', note: 'قهوة' })],
    ['income', (S) => D.addIncome(S, { amount: 700, wallet: 'qnb', note: 'تقديم' })],
    ['transfer+fee', (S) => D.addTransfer(S, { amount: 300, from: 'الأهلي', to: 'كاش', fee: 5 })],
    ['debt new person', (S) => D.addDebt(S, { person: 'محمود خالد', kind: 'i_gave', amount: 40, wallet: 'كاش', create_person: true })],
    ['debt outside wallets', (S) => D.addDebt(S, { person: 'فهمي', kind: 'i_borrowed', amount: 60, wallet: 'none' })],
    ['edit', (S) => D.editEntry(S, { id: 'lt2aaaa', expected_amount: 120, amount: 130, note: 'اوبر' })],
    ['edit transfer date', (S) => D.editEntry(S, { id: 'lt3cccc', expected_amount: 1000, date: '2026-01-05' })],
    ['delete transfer', (S) => D.deleteEntry(S, { id: 'lt3cccc', expected_amount: 1000, confirm: true })],
    ['delete refunded expense', (S) => D.deleteEntry(S, { id: 'lt2bbbb', expected_amount: 900, confirm: true })],
  ];
  const phone = fixture(); // what the phone still holds, before it syncs
  let S = fixture();
  for (const [label, run] of steps) {
    const changes = run(S);
    assert.ok(changes.length, label);
    assert.deepEqual(D.validate(S), [], label);
    same(S, label);
    // the app merges its own older copy with the file: the connector's change must win
    const merged = app.t.mergeS(app.t.bkNorm(clone(phone)), app.t.bkNorm(clone(S)));
    for (const k of ['people', 'tx', 'exp', 'mv']) {
      const key = (a) => Array.from(a, (x) => JSON.stringify(x)).sort().join('\n'); // the app's arrays come from another realm
      assert.equal(key(merged[k]), key(S[k]), label + ': after merge ' + k);
    }
  }
  assert.ok(!S.exp.some((e) => e.of === 'lt3cccc'), 'fee removed with its transfer');
  assert.ok(!('rf' in S.mv.find((m) => m.id === 'lt3dddd')), 'refund link cleared');
});

test('a phone change made after ours is kept by the merge', () => {
  const S = fixture();
  const added = D.addExpense(S, { amount: 20, wallet: 'كاش' })[0];
  const phone = fixture();
  phone.exp.push({ id: 'phone1', fid: '', amt: 33, date: D.today(), note: 'من الموبايل', w: 'cash' });
  phone._mt['exp|phone1'] = Date.now();
  const merged = app.t.mergeS(app.t.bkNorm(phone), app.t.bkNorm(clone(S)));
  assert.ok(merged.exp.some((e) => e.id === 'phone1') && merged.exp.some((e) => e.id === added.id));
});

test('undo puts things back, and refuses once the entry changed again', () => {
  const S = fixture();
  const before = [D.wbal(S, 'cash'), D.wbal(S, 'ahly')];
  const changes = D.deleteEntry(S, { id: 'lt3cccc', expected_amount: 1000, confirm: true });
  D.undoChanges(S, changes, Date.now() + 1);
  assert.deepEqual([D.wbal(S, 'cash'), D.wbal(S, 'ahly')], before);
  assert.deepEqual(D.validate(S), []);
  const edit = clone(D.editEntry(S, { id: 'lt2aaaa', expected_amount: 120, amount: 99 })); // as it comes back from the log
  S.exp.find((e) => e.id === 'lt2aaaa').amt = 98;
  assert.throws(() => D.undoChanges(S, edit), D.UserError);
});

test('unsafe or unclear requests are refused and change nothing', () => {
  const S = fixture();
  const was = JSON.stringify(S);
  const bad = [
    () => D.addExpense(S, { amount: -5, wallet: 'كاش' }),
    () => D.addExpense(S, { amount: 5, wallet: '' }),
    () => D.addExpense(S, { amount: 5, wallet: 'الفيزا' }), // a group
    () => D.addExpense(S, { amount: 5, wallet: 'دولار' }),
    () => D.addExpense(S, { amount: 999999, wallet: 'كاش' }), // more than the wallet has
    () => D.addExpense(S, { amount: 5, wallet: 'كاش', date: '2099-01-01' }),
    () => D.addExpense(S, { amount: 5, wallet: 'كاش', category: 'nope' }),
    () => D.addDebt(S, { person: 'أحمد', kind: 'i_gave', amount: 5, wallet: 'كاش', create_person: true }), // two Ahmeds
    () => D.addDebt(S, { person: 'حد جديد', kind: 'i_gave', amount: 5, wallet: 'كاش' }),
    () => D.editEntry(S, { id: 'lt2aaaa', expected_amount: 121, amount: 1 }),
    () => D.editEntry(S, { id: 'lt2eeee', expected_amount: 1000, amount: 1 }), // loan
    () => D.deleteEntry(S, { id: 'lt3eeee', expected_amount: 250, confirm: true }), // held money
    () => D.deleteEntry(S, { id: 'lt2aaaa', expected_amount: 120 }),
    () => D.deleteEntry(S, { id: 'nope', expected_amount: 1, confirm: true }),
  ];
  for (const f of bad) assert.throws(f, D.UserError, f.toString());
  assert.equal(JSON.stringify(S), was);
});

test('search and people never include phone numbers', () => {
  const S = fixture();
  const out = JSON.stringify([D.summary(S), D.listEntries(S, {}), D.listPeople(S)]);
  assert.ok(!out.includes('0100000'));
  assert.equal(D.listEntries(S, { person: 'فهمي' }).matched, 2);
  assert.equal(D.listEntries(S, { wallet: 'كاش', type: 'expense' }).matched, 2);
});

test('category guessing matches the app for every built-in keyword, with Arabic prefixes', async () => {
  const { CATS } = await import('../src/cats.js');
  const S = fixture();
  const words = CATS.flatMap((c) => c.k.split(/\s+/).filter(Boolean).map((w) => w.replace(/_/g, ' ')));
  const notes = words.flatMap((w) => [w, 'ال' + w, 'وال' + w + ' امبارح', 'دفعت على ' + w, 'x' + w + 'ز']);
  S.exp = notes.map((note, i) => ({ id: 'n' + i, fid: '', amt: 1, date: D.today(), note, w: 'cash' }));
  const A = inApp(S);
  const off = S.exp.filter((e, i) => D.catOf(S, e) !== app.t.catOf(A.exp[i])).map((e) => e.note);
  assert.deepEqual(off, []);
});
