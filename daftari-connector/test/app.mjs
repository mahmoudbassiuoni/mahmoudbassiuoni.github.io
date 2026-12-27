// Loads the real app page in jsdom and exposes the functions the connector copies.
import { readFileSync } from 'node:fs';
import { JSDOM, VirtualConsole } from 'jsdom';
const html = readFileSync(new URL('../../daftari-src/android-app/app/src/main/assets/www/index.html', import.meta.url), 'utf8');
export function loadApp() {
  const start = html.lastIndexOf('<script id="app">');
  // the whole script is one { } block, so the hook goes just before its closing brace
  const end = html.lastIndexOf('}', html.indexOf('</script>', start));
  const hook = ';window.__t={setS:(v)=>{S=v;_rfV++;_pc.tx=null},getS:()=>S,wbal,wsum,wheld,bal,catOf,xa,mergeS,bkValid,bkNorm,ensureW,catTotals,holds};';
  const page = html.slice(0, end) + hook + html.slice(end);
  const errors = [];
  const vc = new VirtualConsole().on('jsdomError', (e) => errors.push(e.message));
  const dom = new JSDOM(page.replace(/<script src=[^>]*><\/script>/g, ''), { url: 'https://example.test/', runScripts: 'dangerously', pretendToBeVisual: true, virtualConsole: vc });
  return { t: dom.window.__t, errors, close: () => dom.window.close() };
}
