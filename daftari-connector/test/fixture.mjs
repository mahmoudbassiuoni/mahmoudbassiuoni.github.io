// Made-up data in the app's shape (no real records).
const t = (n) => new Date(Date.now() - n * 86400000).toISOString().slice(0, 10);
export const fixture = () => ({
  cur: 'ج.م', budget: 4000, usd: 50,
  wallets: [
    { id: 'cash', name: 'كاش', ic: 'wallet' },
    { id: 'visa', name: 'الفيزا', ic: 'card' },
    { id: 'ahly', name: 'الأهلي', ic: 'card', parent: 'visa' },
    { id: 'qnb', name: 'QNB', ic: 'card', parent: 'visa' },
    { id: 'save', name: 'تحويشة', ic: 'lock', frozen: true },
    { id: 'usd', name: 'دولار', ic: 'card', cur: 'USD' },
    { id: 'vc', name: 'رصيد تطبيق', ic: 'card', t: 'app' },
  ],
  people: [{ id: 'p1', name: 'أحمد جمال', phone: '01000000000' }, { id: 'p2', name: 'فهمي', phone: '' }, { id: 'p3', name: 'أحمد سمير', phone: '' }],
  tx: [
    { id: 'lt1aaaa', pid: 'p1', type: 'lent', amt: 500, date: t(20), note: 'سلف', w: 'cash' },
    { id: 'lt1bbbb', pid: 'p2', type: 'took', amt: 300, date: t(9), note: '', w: 'ahly' },
    { id: 'lt1cccc', pid: 'p2', type: 'paidMe', amt: 100, date: t(2), note: '', w: 'ahly' },
    { id: 'lt1dddd', pid: 'p1', type: 'iPaid', amt: 200, date: t(1), note: '', w: 'cash' },
  ],
  exp: [
    { id: 'lt2aaaa', fid: '', amt: 120, date: t(1), note: 'اوبر للكلية', w: 'cash' },
    { id: 'lt2bbbb', fid: '', amt: 900, date: t(3), note: 'تيشيرت', w: 'ahly', cat: 'shop' },
    { id: 'lt2cccc', fid: '', amt: 75.5, date: t(40), note: 'كشري', w: 'cash' },
    { id: 'lt2dddd', fid: '', amt: 10, date: t(3), note: 'عمولة تحويل', w: 'ahly', fee: 1, of: 'lt3cccc' },
    { id: 'lt2eeee', fid: '', amt: 1000, date: t(4), note: 'قسط', w: 'ahly', loan: 'l1' },
    { id: 'lt2ffff', fid: '', amt: 5, date: t(0), note: 'Netflix', w: 'usd', cx: 1, ua: 0.1, _a: 5 },
  ],
  mv: [
    { id: 'lt3aaaa', k: 'in', w: 'ahly', amt: 9000, date: t(10), note: 'مرتب' },
    { id: 'lt3bbbb', k: 'adj', w: 'cash', amt: 2000, date: t(30), start: 1 },
    { id: 'lt3cccc', k: 'tr', w: 'ahly', to: 'cash', amt: 1000, date: t(3), note: '' },
    { id: 'lt3dddd', k: 'in', w: 'ahly', amt: 400, date: t(2), note: 'رجوع من التيشيرت', rf: 'lt2bbbb' },
    { id: 'lt3eeee', k: 'hold', w: 'cash', amt: 250, date: t(5), who: 'علي', hid: 'h1', pr: 'pr1' },
    { id: 'lt3ffff', k: 'adj', w: 'cash', amt: 250, date: t(5), note: 'أمانة دخلت', hid: 'h1', pr: 'pr1' },
    { id: 'lt3gggg', k: 'in', w: 'usd', amt: 1000, date: t(12), cx: 1, ua: 20, _a: 1000 },
    { id: 'lt3hhhh', k: 'in', w: 'save', amt: 3000, date: t(15), note: '' },
  ],
  funds: [], rec: [], gam: [], loans: [{ id: 'l1', n: 10, inst: 1000, total: 10000 }], goals: [],
  catL: { 'تيشيرت': 'shop' },
  _mt: { 'exp|lt2aaaa': 1000 }, _del: { 'exp|old': Date.now() - 1000 },
  contacts: [{ n: 'x', p: '010' }], v: 2, savedAt: Date.now() - 3600000,
});
