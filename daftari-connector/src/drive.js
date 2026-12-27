// Reads and writes the file Daftari already syncs, in the app's private folder on the user's own Google Drive.
import { validate, UserError } from './data.js';

const API = 'https://www.googleapis.com';
export const DATA_FILE = 'daftar-sync.json';
export const LOG_FILE = 'claude-journal.json'; // not "daftar-*", so the app's restore list ignores it

async function call(token, url, init = {}) {
  const r = await fetch(url, { ...init, headers: { ...(init.headers || {}), Authorization: 'Bearer ' + token } });
  if (r.status === 401) throw new UserError('Google sign-in expired. Reconnect the Daftari connector in Claude.');
  if (!r.ok) throw new Error('Google Drive answered ' + r.status);
  return r;
}

export async function findFile(token, name) {
  const q = new URLSearchParams({ spaces: 'appDataFolder', q: `name='${name}'`, orderBy: 'modifiedTime desc', pageSize: '1', fields: 'files(id,name,version,modifiedTime)' });
  const r = await call(token, `${API}/drive/v3/files?${q}`);
  return (await r.json()).files?.[0] || null;
}
const readJson = async (token, id) => (await call(token, `${API}/drive/v3/files/${id}?alt=media`)).json();
const version = async (token, id) => (await (await call(token, `${API}/drive/v3/files/${id}?fields=version`)).json()).version;

async function writeJson(token, name, data, id) {
  const body = JSON.stringify(data);
  if (id) return call(token, `${API}/upload/drive/v3/files/${id}?uploadType=media`, { method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body });
  const b = 'daftari' + crypto.randomUUID();
  const multi = `--${b}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify({ name, parents: ['appDataFolder'] })}\r\n--${b}\r\nContent-Type: application/json\r\n\r\n${body}\r\n--${b}--`;
  return call(token, `${API}/upload/drive/v3/files?uploadType=multipart`, { method: 'POST', headers: { 'Content-Type': 'multipart/related; boundary=' + b }, body: multi });
}

export async function loadData(token) {
  const f = await findFile(token, DATA_FILE);
  if (!f) throw new UserError('No Daftari data on this Google account yet. In the app, sign in with the same account and turn on the automatic Google Drive backup, then open the app once.');
  const data = await readJson(token, f.id);
  if (validate(data).length) throw new UserError('The synced Daftari file looks damaged, so nothing was read or changed. Open the app and run a backup.');
  return { file: f, data };
}

// Read, change, check, write. If the app saved in between, start again from its new copy.
export async function changeData(token, mutate) {
  for (let i = 0; i < 3; i++) {
    const { file, data } = await loadData(token);
    const changes = mutate(data);
    const bad = validate(data);
    if (bad.length) throw new Error('refusing to write an invalid file: ' + bad.join(', '));
    if ((await version(token, file.id)) !== file.version) continue;
    await writeJson(token, DATA_FILE, data, file.id);
    return { data, changes };
  }
  throw new UserError('The app was saving at the same time. Nothing was changed; try again in a moment.');
}

export async function readLog(token) {
  const f = await findFile(token, LOG_FILE);
  if (!f) return { id: null, entries: [] };
  const j = await readJson(token, f.id);
  return { id: f.id, entries: Array.isArray(j.entries) ? j.entries : [] };
}
export async function writeLog(token, log) {
  await writeJson(token, LOG_FILE, { entries: log.entries.slice(-100) }, log.id);
}
