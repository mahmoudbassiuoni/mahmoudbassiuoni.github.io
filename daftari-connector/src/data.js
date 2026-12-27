// Daftari's data rules, kept in step with the app (daftari-src/.../www/index.html).
// Everything here is pure: it reads or changes the parsed daftar-sync.json object and nothing else.
// test/parity.test.mjs checks these results against the app's own functions.
import { CATS } from './cats.js';

export const TZ = 'Africa/Cairo';
const MAX_AMOUNT = 100_000_000;

export class UserError extends Error {}
const fail = (m) => { throw new UserError(m); };

export const r2 = (n) => Math.round((+n || 0) * 100) / 100;
export const today = (now = Date.now()) => new Intl.DateTimeFormat('en-CA', { timeZone: TZ, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now);
export const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 6);

const arr = (S, k) => (Array.isArray(S[k]) ? S[k] : []);

// ---------- wallets ----------
const DEFW = [{ id: 'cash', name: 'كاش', ic: 'wallet' }, { id: 'visa', name: 'الفيزا', ic: 'card' }];
const GRPS = new Set(['cash', 'visa', 'mob']);
export const wallets = (S) => (arr(S, 'wallets').length ? S.wallets : DEFW);
const wallet = (S, id) => wallets(S).find((w) => w.id === id);
export const walletName = (S, id) => (id === 'none' || !id ? '' : wallet(S, id)?.name ?? id);
export const isUSD = (S, id) => wallet(S, id)?.cur === 'USD';
const urate = (S) => (S.usd > 0 ? S.usd : 50);
const kids = (S, id) => wallets(S).filter((w) => w.parent === id);
// A box only groups other wallets; money goes in or out of its children.
export const isLeaf = (S, w) => w.id === 'cash' || !kids(S, w.id).length;

export const TYPES = { took: { s: 1 }, paidMe: { s: -1 }, lent: { s: -1 }, iPaid: { s: 1 } };
const TXW = { took: -1, paidMe: 1, lent: 1, iPaid: -1 };

export function wbal(S, w) {
  const U = isUSD(S, w);
  const A = (x) => (U ? (x.ua != null ? x.ua : x.amt / urate(S)) : x.amt);
  let b = 0;
  for (const m of arr(S, 'mv')) {
    if (m.k === 'in' && m.w === w) b += A(m);
    else if (m.k === 'adj' && m.w === w) b += A(m);
    else if (m.k === 'tr') {
      if (m.w === w) b -= A(m);
      if (m.to === w) b += A(m);
    }
  }
  for (const t of arr(S, 'tx')) if (t.w === w) b += TXW[t.type] * A(t);
  for (const e of arr(S, 'exp')) if (e.w === w) b -= A(e);
  return r2(b);
}
const wbalE = (S, id) => (isUSD(S, id) ? wbal(S, id) * urate(S) : wbal(S, id));

// money held for other people (not his)
export function wheld(S, w) {
  let left = 0;
  for (const m of arr(S, 'mv')) {
    if (m.k !== 'hold' || m.w !== w) continue;
    left += isUSD(S, m.w) ? (m.ua != null ? m.ua : m.amt / urate(S)) : m.amt;
  }
  return r2(left);
}
const wheldE = (S, id) => (isUSD(S, id) ? wheld(S, id) * urate(S) : wheld(S, id));
export const wsum = (S, f) => wallets(S).filter((w) => w.t !== 'app' && f(w)).reduce((a, w) => a + wbalE(S, w.id) - wheldE(S, w.id), 0);

// ---------- refunds: money returned against an expense counts net ----------
export function refundMap(S) {
  const m = {};
  for (const x of arr(S, 'mv')) if (x.k === 'in' && x.rf) m[x.rf] = r2((m[x.rf] || 0) + (+x.amt || 0));
  return m;
}
export const spentOf = (rf, e) => {
  const a = +e.amt || 0;
  const back = rf[e.id] || 0;
  return back ? Math.max(0, r2(a - back)) : a;
};
export const incomeOf = (x) => (x.rf ? 0 : +x.amt || 0);

// ---------- categories ----------
export const cnorm = (s) => String(s || '').toLowerCase().replace(/[\u064B-\u0652\u0640]/g, '').replace(/[أإآٱ]/g, 'ا').replace(/ة/g, 'ه').replace(/ى/g, 'ي').replace(/ؤ/g, 'و').replace(/ئ/g, 'ي').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
const ckey = (s) => cnorm(s).replace(/[\d٠-٩۰-۹]+/g, ' ').replace(/\s+/g, ' ').trim();
export const catList = (S) => [...CATS, ...arr(S, 'catX')];
const catValid = (S, id) => !!id && catList(S).some((c) => c.id === id);
export const catName = (S, id) => (catList(S).find((c) => c.id === id) || CATS[CATS.length - 1]).n;
// Same matching as the app's catGuess, prepared once: the free hosting plan allows only a few milliseconds of work per request.
const CATKW = CATS.flatMap((c) => c.k.split(/\s+/).filter(Boolean).map((w) => [cnorm(w.replace(/_/g, ' ')), c.id]))
  .sort((a, b) => b[0].length - a[0].length)
  .map(([w, id]) => ({ w, id, whole: w.length <= 3 || /^[a-z]+$/.test(w), phrase: w.includes(' ') }));
const PRE = ['', 'ال', 'و', 'ب', 'ل', 'لل', 'وال', 'بال', 'فال', 'ف', 'على'];
const guessed = new Map();
function catGuess(note) {
  const t = ckey(note);
  if (!t) return '';
  let hit = guessed.get(t);
  if (hit !== undefined) return hit;
  const T = ' ' + t + ' ';
  const words = new Set();
  for (const x of t.split(' ')) for (const p of PRE) if (x.startsWith(p)) words.add(x.slice(p.length));
  hit = CATKW.find((k) => (k.whole ? (k.phrase ? T.includes(' ' + k.w + ' ') : words.has(k.w)) : T.includes(k.w)))?.id || '';
  if (guessed.size > 500) guessed.clear();
  guessed.set(t, hit);
  return hit;
}
function catLearned(S, note) {
  const L = S.catL && typeof S.catL === 'object' ? S.catL : {};
  const k = ckey(note);
  if (!k) return '';
  if (catValid(S, L[k])) return L[k];
  const T = ' ' + k + ' ';
  let best = '';
  let bl = 0;
  for (const lk in L) if (lk.length > bl && lk.length >= 3 && catValid(S, L[lk]) && T.includes(' ' + lk + ' ')) { best = L[lk]; bl = lk.length; }
  return best;
}
export function catOf(S, e) {
  if (catValid(S, e.cat)) return e.cat;
  if (e.of) return 'fees';
  const l = catLearned(S, e.note);
  if (l) return l;
  if (e.loan || e.gam) return 'debt';
  if (e.goal) return 'shop';
  let g = catGuess(e.note);
  if (!g && e.fid) {
    const f = arr(S, 'funds').find((q) => q.id === e.fid);
    if (f) g = catLearned(S, f.name) || catGuess(f.name);
  }
  return g || 'other';
}
function resolveCategory(S, v) {
  if (!v) return '';
  const k = cnorm(v);
  const c = catList(S).find((c) => c.id === v) || catList(S).find((c) => cnorm(c.n) === k);
  if (!c) fail(`Unknown category "${v}". Categories: ${catList(S).map((c) => `${c.n} (${c.id})`).join(', ')}`);
  return c.id;
}

// ---------- people ----------
export function personBalances(S) {
  const b = {};
  const last = {};
  for (const t of arr(S, 'tx')) {
    const ty = TYPES[t.type];
    if (!ty) continue;
    b[t.pid] = (b[t.pid] || 0) + ty.s * t.amt;
    if (!last[t.pid] || t.date > last[t.pid]) last[t.pid] = t.date;
  }
  return { b, last };
}
function findPerson(S, name) {
  const k = cnorm(name);
  if (!k) fail('A person name is required.');
  const people = arr(S, 'people');
  const exact = people.filter((p) => cnorm(p.name) === k);
  if (exact.length === 1) return exact[0];
  if (exact.length > 1) fail(`More than one person is named "${name}" in Daftari. This has to be recorded in the app.`);
  const partial = people.filter((p) => cnorm(p.name).includes(k));
  if (partial.length) fail(`No person is named exactly "${name}". Close names: ${partial.map((p) => p.name).join('، ')}. Use one of them exactly, or ask the user whether this is a new person (create_person: true).`);
  return null;
}

// ---------- input checks ----------
function amountIn(v) {
  const n = r2(v);
  if (!Number.isFinite(n) || n <= 0 || n > MAX_AMOUNT) fail('Amount must be a positive number.');
  return n;
}
function dateIn(v) {
  if (!v) return today();
  const ok = /^\d{4}-\d{2}-\d{2}$/.test(v) && !Number.isNaN(Date.parse(v + 'T12:00:00Z')) && new Date(v + 'T12:00:00Z').toISOString().slice(0, 10) === v;
  if (!ok || v < '2000-01-01') fail('Date must be a real date written YYYY-MM-DD.');
  if (v > today()) fail(`Date ${v} is in the future (today in Cairo is ${today()}).`);
  return v;
}
const noteIn = (v) => String(v || '').trim().slice(0, 120);

function walletIn(S, v, label = 'wallet') {
  const k = cnorm(v);
  const list = wallets(S);
  const names = list.filter((w) => isLeaf(S, w)).map((w) => w.name).join('، ');
  if (!k) fail(`The ${label} is required. Wallets: ${names}. Ask the user which one; do not guess.`);
  let hit = list.filter((w) => w.id === v);
  if (!hit.length) hit = list.filter((w) => cnorm(w.name) === k);
  if (hit.length !== 1) fail(`${hit.length ? 'More than one wallet is' : 'No wallet is'} called "${v}". Wallets: ${names}.`);
  if (!isLeaf(S, hit[0])) fail(`"${hit[0].name}" is a group. Pick one of: ${kids(S, hit[0].id).map((w) => w.name).join('، ')}.`);
  if (hit[0].cur === 'USD') fail(`"${hit[0].name}" is a dollar wallet. Record dollar entries in the app.`);
  return hit[0].id;
}
function needFunds(S, w, need) {
  const bal = wbal(S, w);
  if (need > bal + 0.005) fail(`Not enough money: "${walletName(S, w)}" has ${bal}, this needs ${need}. The app does not allow this either.`);
}

// ---------- sync bookkeeping (same merge rules as the app's mergeS) ----------
function touch(S, c, id, now) {
  S._mt = S._mt && typeof S._mt === 'object' ? S._mt : {};
  S._del = S._del && typeof S._del === 'object' ? S._del : {};
  S._mt[c + '|' + id] = now;
  delete S._del[c + '|' + id];
}
function bury(S, c, id, now) {
  touch(S, c, id, now);
  delete S._mt[c + '|' + id];
  S._del[c + '|' + id] = now;
}

// The "balance before → after" line the app shows under an entry.
function balSnap(S, r) {
  const W = [r.w, r.to].filter((w, i, a) => w && w !== 'none' && a.indexOf(w) === i && wallet(S, w));
  if (!W.length) return;
  const without = { ...S, exp: arr(S, 'exp').filter((x) => x !== r && x.of !== r.id), mv: arr(S, 'mv').filter((x) => x !== r), tx: arr(S, 'tx').filter((x) => x !== r) };
  const bw = {};
  for (const w of W) {
    const a = wbal(S, w);
    const b = wbal(without, w);
    if (Math.abs(b - a) > 0.004) bw[w] = [b, a];
  }
  if (Object.keys(bw).length) r.bw = bw;
  r.bt = [r2(wsum(without, () => true)), r2(wsum(S, () => true))];
}

// Every change is returned as a list of {c, id, before, after} so it can be logged and undone.
function insert(S, c, rec, now) {
  if (!Array.isArray(S[c])) S[c] = [];
  S[c].push(rec);
  touch(S, c, rec.id, now);
  return { c, id: rec.id, before: null, after: rec };
}
const entryBase = (date, note) => ({ id: uid(), date, note, tm: Date.now() });

export function addExpense(S, a, now = Date.now()) {
  const amt = amountIn(a.amount);
  const w = walletIn(S, a.wallet);
  const cat = resolveCategory(S, a.category);
  needFunds(S, w, amt);
  const rec = { ...entryBase(dateIn(a.date), noteIn(a.note)), fid: '', amt, w };
  if (cat) rec.cat = cat;
  const ch = [insert(S, 'exp', rec, now)];
  balSnap(S, rec);
  return ch;
}

export function addIncome(S, a, now = Date.now()) {
  const amt = amountIn(a.amount);
  const w = walletIn(S, a.wallet);
  const rec = { ...entryBase(dateIn(a.date), noteIn(a.note)), k: 'in', w, amt };
  const ch = [insert(S, 'mv', rec, now)];
  balSnap(S, rec);
  return ch;
}

export function addTransfer(S, a, now = Date.now()) {
  const amt = amountIn(a.amount);
  const from = walletIn(S, a.from, 'source wallet');
  const to = walletIn(S, a.to, 'destination wallet');
  if (from === to) fail('Source and destination are the same wallet.');
  const fee = a.fee ? amountIn(a.fee) : 0;
  needFunds(S, from, r2(amt + fee));
  const date = dateIn(a.date);
  const rec = { ...entryBase(date, noteIn(a.note)), k: 'tr', w: from, to, amt };
  const ch = [insert(S, 'mv', rec, now)];
  if (fee) ch.push(insert(S, 'exp', { id: uid(), fid: '', amt: fee, date, note: 'عمولة تحويل', w: from, fee: 1, of: rec.id, tm: Date.now() }, now));
  balSnap(S, rec);
  return ch;
}

export const DEBT_KINDS = { i_gave: 'took', they_paid_me_back: 'paidMe', i_borrowed: 'lent', i_paid_them_back: 'iPaid' };
export function addDebt(S, a, now = Date.now()) {
  const type = DEBT_KINDS[a.kind];
  if (!type) fail(`kind must be one of: ${Object.keys(DEBT_KINDS).join(', ')}`);
  const amt = amountIn(a.amount);
  const fromNowhere = a.wallet === 'none';
  const w = fromNowhere ? null : walletIn(S, a.wallet);
  if (w && TXW[type] < 0) needFunds(S, w, amt);
  const date = dateIn(a.date);
  const ch = [];
  let p = findPerson(S, a.person);
  if (!p) {
    if (!a.create_person) fail(`"${a.person}" is not in Daftari. Ask the user whether to add them, then call again with create_person: true.`);
    p = { id: uid(), name: String(a.person).trim().slice(0, 40), phone: '' };
    ch.push(insert(S, 'people', p, now));
  }
  const rec = { ...entryBase(date, noteIn(a.note)), pid: p.id, type, amt };
  if (w) rec.w = w;
  ch.push(insert(S, 'tx', rec, now));
  if (w) balSnap(S, rec);
  return ch;
}

// ---------- edit / delete ----------
const ENTRY_LISTS = ['exp', 'mv', 'tx'];
function findEntry(S, id) {
  for (const c of ENTRY_LISTS) {
    const rec = arr(S, c).find((x) => x.id === id);
    if (rec) return { c, rec };
  }
  return fail(`No entry has the id "${id}". List the entries again and use an id from there.`);
}
// Entries that belong to a loan, a saving group, a goal or money held for someone have side effects in the app.
function lockedReason(S, c, rec) {
  if (rec.loan) return 'a loan installment';
  if (rec.gam) return 'part of a saving group (جمعية)';
  if (rec.goal) return 'part of a saving goal';
  if (rec.hid || rec.pr) return 'money held for someone (أمانة)';
  if (rec.start || rec.k === 'gl' || rec.k === 'hold') return 'an opening balance or reserved money';
  if (c === 'exp' && rec.of) return 'a fee that belongs to another entry (change that entry instead)';
  if (isUSD(S, rec.w) || isUSD(S, rec.to)) return 'a dollar wallet entry';
  return '';
}
function mustBe(S, id, expected) {
  const found = findEntry(S, id);
  const why = lockedReason(S, found.c, found.rec);
  if (why) fail(`This entry is ${why}. Change it from the app.`);
  if (r2(expected) !== r2(found.rec.amt)) fail(`Safety check failed: entry ${id} has amount ${found.rec.amt}, not ${expected}. List the entries again and confirm which one the user means.`);
  return found;
}

export function editEntry(S, a, now = Date.now()) {
  const { c, rec } = mustBe(S, a.id, a.expected_amount);
  const next = { ...rec };
  if (a.amount != null) next.amt = amountIn(a.amount);
  if (a.date) next.date = dateIn(a.date);
  if (a.note != null) next.note = noteIn(a.note);
  if (a.category) {
    if (c !== 'exp') fail('Only expenses have a category.');
    next.cat = resolveCategory(S, a.category);
  }
  if (a.wallet) {
    if (c === 'mv' && rec.k === 'tr') fail('To move a transfer between other wallets, delete it and add it again.');
    next.w = walletIn(S, a.wallet);
  }
  if (JSON.stringify(next) === JSON.stringify(rec)) fail('Nothing to change.');
  delete next.bw;
  delete next.bt;
  const changes = [{ c, id: rec.id, before: rec, after: next }];
  // fees follow their entry's date and wallet
  for (const kid of arr(S, 'exp').filter((e) => e.of === rec.id)) {
    if (kid.date !== next.date || kid.w !== next.w) changes.push({ c: 'exp', id: kid.id, before: kid, after: { ...kid, date: next.date, w: next.w } });
  }
  const before = new Map(wallets(S).map((w) => [w.id, wbal(S, w.id)]));
  for (const ch of changes) {
    S[ch.c] = S[ch.c].map((x) => (x.id === ch.id ? ch.after : x));
    touch(S, ch.c, ch.id, now);
  }
  for (const w of wallets(S)) {
    const after = wbal(S, w.id);
    if (after < -0.005 && after < before.get(w.id) - 0.005) fail(`This change would leave "${w.name}" at ${after}. The app does not allow that.`);
  }
  return changes;
}

export function deleteEntry(S, a, now = Date.now()) {
  if (a.confirm !== true) fail('Deleting needs confirm: true, and only after the user has said to delete this exact entry.');
  const { c, rec } = mustBe(S, a.id, a.expected_amount);
  const changes = [{ c, id: rec.id, before: rec, after: null }];
  for (const kid of arr(S, 'exp').filter((e) => e.of === rec.id)) changes.push({ c: 'exp', id: kid.id, before: kid, after: null });
  // returned money linked to a deleted expense goes back to being ordinary income
  if (c === 'exp') for (const m of arr(S, 'mv').filter((x) => x.rf === rec.id)) { const n = { ...m }; delete n.rf; changes.push({ c: 'mv', id: m.id, before: m, after: n }); }
  for (const ch of changes) {
    if (ch.after) { S[ch.c] = S[ch.c].map((x) => (x.id === ch.id ? ch.after : x)); touch(S, ch.c, ch.id, now); }
    else { S[ch.c] = S[ch.c].filter((x) => x.id !== ch.id); bury(S, ch.c, ch.id, now); }
  }
  return changes;
}

// Puts back what one logged change replaced, unless the records were changed again since.
export function undoChanges(S, changes, now = Date.now()) {
  const same = (a, b) => {
    const strip = (x) => { const { bw, bt, ...rest } = x; return JSON.stringify(Object.keys(rest).sort().map((k) => [k, rest[k]])); };
    return strip(a) === strip(b);
  };
  for (const ch of changes) {
    const cur = arr(S, ch.c).find((x) => x.id === ch.id);
    if (ch.after ? !cur || !same(cur, ch.after) : !!cur) fail('These entries were changed again after that edit, so it cannot be undone automatically. Fix it by editing the entry.');
  }
  const out = [];
  for (const ch of [...changes].reverse()) {
    if (!ch.before) {
      if (ch.c === 'people' && arr(S, 'tx').some((t) => t.pid === ch.id)) continue; // keep a person who has other entries
      S[ch.c] = S[ch.c].filter((x) => x.id !== ch.id);
      bury(S, ch.c, ch.id, now);
      out.push({ c: ch.c, id: ch.id, before: ch.after, after: null });
    } else {
      if (ch.after) S[ch.c] = S[ch.c].map((x) => (x.id === ch.id ? ch.before : x));
      else S[ch.c] = [...arr(S, ch.c), ch.before];
      touch(S, ch.c, ch.id, now);
      out.push({ c: ch.c, id: ch.id, before: ch.after, after: ch.before });
    }
  }
  return out;
}

// Same hard checks the app runs before it accepts a synced file (bkValid). A file that fails would be overwritten by the app.
export function validate(d) {
  const P = [];
  if (!d || typeof d !== 'object' || Array.isArray(d) || !Array.isArray(d.people)) return ['not a Daftari file'];
  for (const k of ['tx', 'exp', 'mv', 'funds', 'wallets', 'gam', 'loans', 'goals', 'rec']) if (d[k] != null && !Array.isArray(d[k])) P.push(k + ' is not a list');
  if (P.length) return P;
  const isD = (x) => typeof x === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(x) && !Number.isNaN(Date.parse(x));
  const isN = (x) => typeof x === 'number' && Number.isFinite(x);
  const isS = (x) => typeof x === 'string' && x.length > 0;
  const ids = new Set();
  const check = (k, x, ok) => {
    if (!x || !isS(x.id) || !ok) return P.push(`bad record in ${k}`);
    if (ids.has(k + '|' + x.id)) P.push(`repeated id in ${k}`);
    ids.add(k + '|' + x.id);
  };
  for (const x of d.people) check('people', x, x && typeof x.name === 'string');
  for (const x of d.wallets || []) check('wallets', x, x && typeof x.name === 'string');
  for (const x of d.tx || []) check('tx', x, x && TYPES[x.type] && isN(x.amt) && x.amt >= 0 && isD(x.date));
  for (const x of d.exp || []) check('exp', x, x && isN(x.amt) && isD(x.date));
  for (const x of d.mv || []) check('mv', x, x && ['in', 'tr', 'adj', 'gl', 'hold'].includes(x.k) && isN(x.amt) && isD(x.date) && (x.k !== 'tr' || isS(x.to)));
  return P;
}

// ---------- reading ----------
export function summary(S) {
  const rf = refundMap(S);
  const month = today().slice(0, 7);
  const prev = new Date(month + '-15T12:00:00Z');
  prev.setUTCMonth(prev.getUTCMonth() - 1);
  const lastMonth = prev.toISOString().slice(0, 7);
  const monthly = (m) => {
    const exps = arr(S, 'exp').filter((e) => e.date.startsWith(m));
    const byCategory = {};
    for (const e of exps) { const n = catName(S, catOf(S, e)); byCategory[n] = r2((byCategory[n] || 0) + spentOf(rf, e)); }
    return {
      month: m,
      spent: r2(exps.reduce((a, e) => a + spentOf(rf, e), 0)),
      income: r2(arr(S, 'mv').filter((x) => x.k === 'in' && !x.start && x.date.startsWith(m)).reduce((a, x) => a + incomeOf(x), 0)),
      byCategory,
    };
  };
  const { b } = personBalances(S);
  const owed = arr(S, 'people').map((p) => r2(b[p.id] || 0));
  return {
    today: today(),
    currency: S.cur || 'ج.م',
    wallets: wallets(S).map((w) => ({
      name: w.name,
      balance: isLeaf(S, w) ? wbal(S, w.id) : r2(wbal(S, w.id) + kids(S, w.id).reduce((a, k) => a + wbal(S, k.id), 0)),
      ...(isLeaf(S, w) ? {} : { group: true }),
      ...(w.parent ? { inside: walletName(S, w.parent) } : {}),
      ...(w.cur === 'USD' ? { dollars: true } : {}),
      ...(w.frozen ? { savings: true } : {}),
      ...(wheld(S, w.id) ? { heldForOthers: wheld(S, w.id) } : {}),
    })),
    available: r2(wsum(S, (w) => !w.frozen)),
    savings: r2(wsum(S, (w) => w.frozen)),
    owedToUser: r2(owed.filter((x) => x > 0).reduce((a, x) => a + x, 0)),
    userOwes: r2(-owed.filter((x) => x < 0).reduce((a, x) => a + x, 0)),
    thisMonth: monthly(month),
    lastMonth: monthly(lastMonth),
    monthlyBudget: S.budget || 0,
    categories: catList(S).map((c) => ({ id: c.id, name: c.n })),
  };
}

const TX_KIND = Object.fromEntries(Object.entries(DEBT_KINDS).map(([k, v]) => [v, k]));
export function describe(S, c, rec) {
  const o = { id: rec.id, date: rec.date, amount: rec.amt, note: rec.note || undefined };
  if (c === 'people') return { id: rec.id, type: 'person', name: rec.name };
  if (c === 'exp') Object.assign(o, { type: rec.of ? 'fee' : 'expense', wallet: walletName(S, rec.w), category: catName(S, catOf(S, rec)) });
  else if (c === 'tx') Object.assign(o, { type: 'debt', kind: TX_KIND[rec.type], person: arr(S, 'people').find((p) => p.id === rec.pid)?.name, wallet: walletName(S, rec.w) || undefined });
  else if (rec.k === 'tr') Object.assign(o, { type: 'transfer', from: walletName(S, rec.w), to: walletName(S, rec.to) });
  else Object.assign(o, { type: { in: 'income', adj: 'balance_correction', gl: 'reserved_for_goal', hold: 'held_for_someone' }[rec.k] || rec.k, wallet: walletName(S, rec.w) });
  return o;
}

export function listEntries(S, f = {}) {
  const k = f.text ? cnorm(f.text) : '';
  const person = f.person ? cnorm(f.person) : '';
  const wl = f.wallet ? cnorm(f.wallet) : '';
  const cat = f.category ? resolveCategory(S, f.category) : '';
  const all = ENTRY_LISTS.flatMap((c) => arr(S, c).map((rec) => ({ c, rec })));
  const rows = [];
  for (const { c, rec } of all) {
    if (f.from && rec.date < f.from) continue;
    if (f.to && rec.date > f.to) continue;
    if (cat && !(c === 'exp' && catOf(S, rec) === cat)) continue;
    const d = describe(S, c, rec);
    if (f.type && d.type !== f.type) continue;
    if (wl && ![d.wallet, d.from, d.to].some((n) => n && cnorm(n) === wl)) continue;
    if (person && !(d.person && cnorm(d.person).includes(person))) continue;
    if (k && !cnorm(`${rec.note || ''} ${d.person || ''}`).includes(k)) continue;
    rows.push({ d, t: rec.tm || parseInt(String(rec.id).slice(0, 8), 36) || 0 });
  }
  rows.sort((a, b) => b.d.date.localeCompare(a.d.date) || b.t - a.t);
  const limit = Math.min(Math.max(1, f.limit || 50), 300);
  const total = r2(rows.reduce((a, x) => a + (+x.d.amount || 0), 0));
  return { matched: rows.length, sumOfAmounts: total, shown: Math.min(limit, rows.length), entries: rows.slice(0, limit).map((x) => x.d) };
}

export function listPeople(S) {
  const { b, last } = personBalances(S);
  return arr(S, 'people').map((p) => {
    const v = r2(b[p.id] || 0);
    return { name: p.name, owesUser: v > 0 ? v : 0, userOwes: v < 0 ? -v : 0, lastEntry: last[p.id] };
  });
}
