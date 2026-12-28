// Daftari connector: a remote MCP server on Cloudflare Workers.
// Sign-in is the user's own Google account; only the address in ALLOWED_EMAIL gets in.
// The server keeps no copy of the money data: each request reads the file from the user's Drive.
import { OAuthProvider, AuthorizationError } from '@cloudflare/workers-oauth-provider';
import { handleMcp } from './mcp.js';
import { UserError } from './data.js';

const GOOGLE_AUTH = 'https://accounts.google.com/o/oauth2/v2/auth';
const GOOGLE_TOKEN = 'https://oauth2.googleapis.com/token';
const DRIVE_SCOPE = 'https://www.googleapis.com/auth/drive.appdata';

// A value copied out of the downloaded JSON often brings its quotes, a comma or a line break with it.
const setting = (env, name) => String(env[name] || '').trim().replace(/,$/, '').replace(/^["']+|["']+$/g, '').trim();
const allowed = (env) => setting(env, 'ALLOWED_EMAIL').toLowerCase().split(',').map((s) => s.trim()).filter(Boolean);

// Access may only be handed to Claude's own callback, or to an app on the user's own computer (Claude Code).
export function redirectAllowed(uri) {
  let u;
  try { u = new URL(uri); } catch { return false; }
  if (u.protocol === 'https:') return u.hostname === 'claude.ai' || u.hostname === 'claude.com';
  return u.protocol === 'http:' && (u.hostname === 'localhost' || u.hostname === '127.0.0.1');
}

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
const page = (title, body, status = 200, headers = new Headers()) => {
  headers.set('Content-Type', 'text/html; charset=utf-8');
  headers.set('Cache-Control', 'no-store');
  headers.set('X-Frame-Options', 'DENY');
  return new Response(
    `<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
<style>body{font-family:system-ui,sans-serif;max-width:26rem;margin:3rem auto;padding:0 1rem;line-height:1.7}button{font:inherit;padding:.6rem 1.4rem;border-radius:.6rem;border:1px solid #888;margin-inline-end:.5rem;cursor:pointer}button[value=approve]{background:#0f7a5a;color:#fff;border-color:#0f7a5a}</style>
<h2>${esc(title)}</h2>${body}</html>`,
    { status, headers },
  );
};

const callbackUrl = (req) => new URL('/callback', req.url).href;

async function authorize(request, env) {
  const oauth = env.OAUTH_PROVIDER;
  if (request.method === 'GET') {
    const asked = await oauth.parseAuthRequest(request);
    if (!redirectAllowed(asked.redirectUri)) return page('مرفوض', '<p>الطلب ده مش جاي من Claude، فاترفض.</p>', 403);
    const info = await oauth.describeConsent(asked);
    const consent = await oauth.beginConsent(asked);
    return page(
      'ربط دفتري بـ Claude',
      `<p><b>${esc(info.clientName)}</b> (${esc(info.redirectHost)}) عاوز يقرا ويعدّل بيانات دفتري بتاعتك.</p>
<p>بعد الموافقة هتسجّل دخول بحساب جوجل اللي دفتري بيحفظ عليه. وافق بس لو إنت اللي بدأت الربط دلوقتي.</p>
<form method="post" action="/authorize"><input type="hidden" name="handle" value="${esc(consent.handle)}"><button name="decision" value="approve">موافق</button><button name="decision" value="deny">إلغاء</button></form>`,
      200,
      consent.headers,
    );
  }
  if (request.method === 'POST') {
    const form = await request.formData();
    const handle = String(form.get('handle'));
    if (form.get('decision') !== 'approve') {
      const denied = await oauth.denyConsent(request, handle);
      return new Response(null, { status: 302, headers: denied.headers });
    }
    const approved = await oauth.approveConsent(request, handle);
    const up = await oauth.beginUpstream(approved.request, { headers: approved.headers });
    const to = new URL(GOOGLE_AUTH);
    to.search = new URLSearchParams({
      client_id: setting(env, 'GOOGLE_CLIENT_ID'),
      redirect_uri: callbackUrl(request),
      response_type: 'code',
      scope: `openid email ${DRIVE_SCOPE}`,
      access_type: 'offline',
      prompt: 'consent select_account',
      state: up.state,
    }).toString();
    up.headers.set('Location', to.href);
    return new Response(null, { status: 302, headers: up.headers });
  }
  return new Response(null, { status: 405 });
}

async function callback(request, env) {
  const oauth = env.OAUTH_PROVIDER;
  const { request: asked, headers } = await oauth.finishUpstream(request);
  const url = new URL(request.url);
  const stop = (msg, status = 403) => page('مقدرتش أكمّل الربط', `<p>${esc(msg)}</p>`, status, headers);
  const code = url.searchParams.get('code');
  if (!code) return stop('تسجيل الدخول اتلغى.');
  const r = await fetch(GOOGLE_TOKEN, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ code, client_id: setting(env, 'GOOGLE_CLIENT_ID'), client_secret: setting(env, 'GOOGLE_CLIENT_SECRET'), redirect_uri: callbackUrl(request), grant_type: 'authorization_code' }),
  });
  if (!r.ok) {
    // Only Google's short error code is shown, never a setting's value.
    const code = String((await r.json().catch(() => ({}))).error || '');
    const why = code === 'invalid_client' ? 'قيمة GOOGLE_CLIENT_SECRET أو GOOGLE_CLIENT_ID غلط، أو الـ secret ده متعطّل.' : 'راجع GOOGLE_CLIENT_ID و GOOGLE_CLIENT_SECRET في إعدادات السيرفر.';
    console.error('google token', code);
    return stop(`جوجل رفض تسجيل الدخول. ${why} (${/^[a-z_]{1,40}$/.test(code) ? code : r.status})`, 502);
  }
  const tok = await r.json();
  // The id token came straight from Google over TLS, so its claims can be read without checking the signature again.
  let who = {};
  try {
    const part = tok.id_token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    who = JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(part), (c) => c.charCodeAt(0))));
  } catch { return stop('رد جوجل ناقص.', 502); }
  const email = String(who.email || '').toLowerCase();
  const issuerOk = who.iss === 'https://accounts.google.com' || who.iss === 'accounts.google.com';
  if (!issuerOk || who.aud !== setting(env, 'GOOGLE_CLIENT_ID') || who.email_verified !== true || !allowed(env).includes(email)) return stop('الحساب ده مش مسموح له يدخل على السيرفر ده.');
  if (!String(tok.scope || '').split(' ').includes(DRIVE_SCOPE)) return stop('لازم تعلّم على صلاحية بيانات التطبيق في Drive وإنت بتسجّل الدخول. ابدأ الربط من تاني.');
  if (!tok.refresh_token) return stop('جوجل مبعتش تصريح دائم. شيل صلاحية التطبيق من حسابك وابدأ من تاني.', 502);
  const { redirectTo } = await oauth.completeAuthorization({
    request: asked,
    userId: who.sub,
    metadata: {},
    scope: asked.scope,
    props: { email, google: tok.refresh_token }, // encrypted in storage; only the token holder can unlock it
  });
  headers.set('Location', redirectTo);
  return new Response(null, { status: 302, headers });
}

const cache = new Map();
async function googleToken(env, refreshToken) {
  const hit = cache.get(refreshToken);
  if (hit && hit.exp > Date.now() + 60_000) return hit.at;
  const r = await fetch(GOOGLE_TOKEN, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ client_id: setting(env, 'GOOGLE_CLIENT_ID'), client_secret: setting(env, 'GOOGLE_CLIENT_SECRET'), refresh_token: refreshToken, grant_type: 'refresh_token' }),
  });
  if (!r.ok) throw new UserError('Google sign-in expired or was revoked. Reconnect the Daftari connector in Claude.');
  const t = await r.json();
  cache.set(refreshToken, { at: t.access_token, exp: Date.now() + (t.expires_in || 3600) * 1000 });
  return t.access_token;
}

const api = {
  async fetch(request, env, ctx) {
    // Re-checked on every request, so removing an address from ALLOWED_EMAIL cuts it off at once.
    if (!allowed(env).includes(ctx.props?.email)) return new Response('Forbidden', { status: 403 });
    return handleMcp(request, () => googleToken(env, ctx.props.google));
  },
};

const site = {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    try {
      if (pathname === '/authorize') return await authorize(request, env);
      if (pathname === '/callback') return await callback(request, env);
    } catch (e) {
      if (e instanceof AuthorizationError) return page('مقدرتش أكمّل الربط', '<p>الصفحة دي انتهت. ابدأ الربط من تاني من Claude.</p>', 400);
      console.error(pathname, e.message);
      return page('مقدرتش أكمّل الربط', '<p>حصلت مشكلة. ابدأ الربط من تاني من Claude.</p>', 500);
    }
    if (pathname === '/') return page('كونكتور دفتري', '<p>ده سيرفر خاص. بيتضاف من إعدادات Claude، تحت Connectors.</p>');
    return new Response('Not found', { status: 404 });
  },
};

// The provider needs the server's own public address, which is only known from the request (workers.dev name or a custom domain).
const providers = new Map();
function providerFor(origin) {
  let p = providers.get(origin);
  if (!p) {
    p = new OAuthProvider({
      apiRoute: '/mcp',
      apiHandler: api,
      defaultHandler: site,
      authorizeEndpoint: '/authorize',
      tokenEndpoint: '/token',
      clientRegistrationEndpoint: '/register',
      scopesSupported: ['daftari', 'offline_access'],
      resourceMetadata: { resource: origin + '/mcp', authorization_servers: [origin], resource_name: 'Daftari' },
      // stays connected while it is used; lapses after six idle months
      refreshTokenTTL: 180 * 86400,
      refreshTokenIdleTTL: 180 * 86400,
    });
    providers.set(origin, p);
  }
  return p;
}

export default {
  fetch: (request, env, ctx) => providerFor(new URL(request.url).origin).fetch(request, env, ctx),
};
