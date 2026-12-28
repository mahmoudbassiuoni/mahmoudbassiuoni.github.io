// Runs the built worker in Cloudflare's local runtime with a fake Google, and goes through the whole connect flow.
import { test, after } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createHash, randomBytes } from 'node:crypto';
import { Miniflare, convertV4MiniflareOptions, Response as MfResponse } from 'miniflare';
import { fixture } from './fixture.mjs';

const BASE = 'https://daftari.test';
const CLAUDE_CB = 'https://claude.ai/api/mcp/auth_callback';
// pasted the way people paste them: with quotes, a comma, spaces
const ENV = { GOOGLE_CLIENT_ID: ' "gid",\n', GOOGLE_CLIENT_SECRET: '"gsecret" ', ALLOWED_EMAIL: ' me@example.com ' };
let googleSecret = 'gsecret';
let email = 'me@example.com';

// fake Google: token endpoint + the app's private Drive folder
const files = new Map([['f1', { name: 'daftar-sync.json', version: 1, data: fixture() }]]);
const json = (o, status = 200) => new MfResponse(JSON.stringify(o), { status, headers: { 'Content-Type': 'application/json' } });
async function google(req) {
  const u = new URL(req.url);
  if (u.host === 'oauth2.googleapis.com') {
    const p = new URLSearchParams(await req.text());
    assert.equal(p.get('client_id'), 'gid');
    if (p.get('client_secret') !== googleSecret) return json({ error: 'invalid_client' }, 401);
    const claims = { iss: 'https://accounts.google.com', aud: 'gid', sub: '42', email, email_verified: true };
    return json({ access_token: 'at', expires_in: 3600, scope: 'openid email https://www.googleapis.com/auth/drive.appdata', ...(p.get('grant_type') === 'authorization_code' ? { refresh_token: 'rt-secret', id_token: 'x.' + Buffer.from(JSON.stringify(claims)).toString('base64url') + '.y' } : {}) });
  }
  assert.equal(req.headers.get('authorization'), 'Bearer at');
  const id = u.pathname.split('/').pop();
  if (u.pathname === '/drive/v3/files') {
    const name = /name='(.+)'/.exec(u.searchParams.get('q'))[1];
    return json({ files: [...files].filter(([, f]) => f.name === name).map(([i, f]) => ({ id: i, name, version: String(f.version), modifiedTime: new Date().toISOString() })) });
  }
  if (u.pathname.startsWith('/drive/v3/files/')) {
    const f = files.get(id);
    return u.searchParams.get('alt') === 'media' ? json(f.data) : json({ version: String(f.version) });
  }
  if (u.pathname.startsWith('/upload/')) {
    if (req.method === 'PATCH') { const f = files.get(id); f.data = JSON.parse(await req.text()); f.version++; return json({ id }); }
    const parts = (await req.text()).split('\r\n\r\n');
    const name = JSON.parse(parts[1].split('\r\n')[0]).name;
    files.set('f' + (files.size + 1), { name, version: 1, data: JSON.parse(parts[2].split('\r\n')[0]) });
    return json({ id: 'f' + files.size });
  }
  return json({ error: 'unexpected ' + req.url }, 500);
}

const mf = new Miniflare(convertV4MiniflareOptions({
  workers: [
    {
      name: 'daftari',
      modules: [{ type: 'ESModule', path: 'index.js', contents: readFileSync(new URL('../dist/index.js', import.meta.url), 'utf8') }],
      compatibilityDate: '2026-12-01',
      compatibilityFlags: [],
      kvNamespaces: ['OAUTH_KV'],
      bindings: ENV,
      outboundService: google,
    },
  ],
}));
const get = (path, init = {}) => mf.dispatchFetch(path.startsWith('http') ? path : BASE + path, { redirect: 'manual', ...init });
const form = (o, headers = {}) => ({ method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded', ...headers }, body: new URLSearchParams(o).toString() });
const cookiesOf = (r) => r.headers.getSetCookie().map((c) => c.split(';')[0]).join('; ');

const register = async (redirect) => (await get('/register', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ client_name: 'Claude', redirect_uris: [redirect], token_endpoint_auth_method: 'none', grant_types: ['authorization_code', 'refresh_token'], response_types: ['code'] }) })).json();

async function authorize(redirect = CLAUDE_CB) {
  const client = await register(redirect);
  const verifier = randomBytes(32).toString('base64url');
  const q = new URLSearchParams({ response_type: 'code', client_id: client.client_id, redirect_uri: redirect, state: 's1', code_challenge: createHash('sha256').update(verifier).digest('base64url'), code_challenge_method: 'S256', scope: 'daftari offline_access', resource: BASE + '/mcp' });
  return { client, verifier, page: await get('/authorize?' + q) };
}

async function connect() {
  const { client, verifier, page } = await authorize();
  assert.equal(page.status, 200);
  const handle = /name="handle" value="([^"]+)"/.exec(await page.text())[1];
  const toGoogle = await get('/authorize', form({ handle: handle.replace(/&#(\d+);/g, (_, n) => String.fromCharCode(n)), decision: 'approve' }, { Cookie: cookiesOf(page), Origin: BASE }));
  assert.equal(toGoogle.status, 302, await toGoogle.clone().text());
  const g = new URL(toGoogle.headers.get('location'));
  assert.equal(g.host, 'accounts.google.com');
  assert.match(g.searchParams.get('scope'), /drive\.appdata/);
  const back = await get('/callback?code=c&state=' + encodeURIComponent(g.searchParams.get('state')), { headers: { Cookie: cookiesOf(toGoogle) } });
  if (back.status !== 302) return { status: back.status, text: await back.text() };
  const to = new URL(back.headers.get('location'));
  assert.equal(to.origin + to.pathname, CLAUDE_CB);
  const tok = await (await get('/token', form({ grant_type: 'authorization_code', code: to.searchParams.get('code'), client_id: client.client_id, redirect_uri: CLAUDE_CB, code_verifier: verifier }))).json();
  return { status: 302, client, tok };
}

after(() => mf.dispose());
let token;
let n = 0;
const rpc = async (method, params, auth = token) => {
  const r = await get('/mcp', { method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', ...(auth ? { Authorization: 'Bearer ' + auth } : {}) }, body: JSON.stringify({ jsonrpc: '2.0', id: ++n, method, params }) });
  return { status: r.status, headers: r.headers, body: r.status === 200 ? (await r.json()) : await r.text() };
};
const call = async (name, args = {}) => {
  const r = await rpc('tools/call', { name, arguments: args });
  assert.equal(r.status, 200, String(r.body));
  const res = r.body.result;
  const text = res.content[0].text;
  return { isError: !!res.isError, text, data: res.isError || !text.startsWith('{') ? null : JSON.parse(text) };
};

test('no token, no data', async () => {
  const r = await rpc('tools/list', {}, null);
  assert.equal(r.status, 401);
  assert.match(r.headers.get('www-authenticate'), /resource_metadata/);
});

test('only Claude can ask for access', async () => {
  const { page } = await authorize('https://evil.example/cb');
  assert.equal(page.status, 403);
});

test('another Google account is turned away', async () => {
  email = 'someone@else.com';
  assert.equal((await connect()).status, 403);
  email = 'me@example.com';
});

test('a rejected secret says which way it failed, without showing any value', async () => {
  googleSecret = 'something-else';
  const r = await connect();
  assert.equal(r.status, 502);
  assert.match(r.text, /invalid_client/);
  assert.ok(!r.text.includes('gsecret'));
  googleSecret = 'gsecret';
});

test('the owner connects and reads', async () => {
  const c = await connect();
  assert.equal(c.status, 302);
  assert.ok(c.tok.access_token && c.tok.refresh_token);
  token = c.tok.access_token;
  const init = await rpc('initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 't', version: '1' } });
  assert.equal(init.body.result.serverInfo.name, 'daftari');
  const names = (await rpc('tools/list', {})).body.result.tools.map((t) => t.name).sort();
  assert.deepEqual(names, ['add_debt', 'add_expense', 'add_income', 'add_transfer', 'delete_entry', 'edit_entry', 'get_summary', 'list_changes', 'list_entries', 'list_people', 'undo_last_change']);
  const s = await call('get_summary');
  assert.ok(s.data.wallets.some((w) => w.name === 'كاش'));
  // refresh keeps working
  const again = await (await get('/token', form({ grant_type: 'refresh_token', refresh_token: c.tok.refresh_token, client_id: c.client.client_id }))).json();
  assert.ok(again.access_token);
  token = again.access_token;
});

test('add, list, edit, delete, undo through the server', async () => {
  const data = () => files.get('f1').data;
  const added = await call('add_expense', { amount: 45, wallet: 'كاش', note: 'فطار' });
  assert.ok(!added.isError, added.text);
  const id = added.data.done[0].id;
  assert.ok(data().exp.some((e) => e.id === id && e.amt === 45 && e.tm));
  assert.ok(data()._mt['exp|' + id]);
  assert.equal(data().contacts.length, 1, 'the rest of the file is kept');
  assert.equal((await call('list_entries', { text: 'فطار' })).data.matched, 1);
  assert.ok(!(await call('edit_entry', { id, expected_amount: 45, amount: 50 })).isError);
  assert.ok((await call('delete_entry', { id, expected_amount: 45, confirm: true })).isError, 'stale amount refused');
  assert.ok(!(await call('delete_entry', { id, expected_amount: 50, confirm: true })).isError);
  assert.ok(!data().exp.some((e) => e.id === id) && data()._del['exp|' + id]);
  const undo = await call('undo_last_change');
  assert.ok(!undo.isError, undo.text);
  assert.equal(data().exp.find((e) => e.id === id).amt, 50);
  const log = await call('list_changes');
  assert.deepEqual(log.data.changes.map((c) => c.action), ['undo', 'delete_entry', 'edit_entry', 'add_expense']);
  const before = JSON.stringify(data());
  assert.ok((await call('add_expense', { amount: 1e9, wallet: 'كاش' })).isError);
  assert.equal(JSON.stringify(data()), before);
});
