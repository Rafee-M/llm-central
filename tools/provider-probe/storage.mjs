// Storage probe (providers.md §4.1, summary.md 5.19): WHAT a chat site leaves on disk besides the cache, and what each
// way of clearing leaves behind. For each URL, in a FRESH browser profile (like a new account container):
//   1. visit      = open the page, wait until the network is quiet + --idle seconds (service workers install, the
//                   page fills its storage), close the browser; measure every folder of the profile;
//   2. cache      = reopen, clear the HTTP + code caches only (what the app's "Clear cache" and WebView's
//                   clearCache(true) do), close, measure;
//   3. keep-login = reopen, copy every cookie, delete ALL site data of every origin (storage, service workers, cache
//                   storage, IndexedDB, caches, cookies), put the cookies back, close, measure (the planned
//                   "Delete site data, keep logins").
// Folder groups: HTTP cache / JS + WASM code cache (WebView: the app's cache folder) and site data (WebView:
// app_webview/<profile>/, never touched by Android's "Clear cache"). Desktop Chromium's layout, not a phone's
// WebView; signed out. Development only (live sites; some refuse automated browsers); not part of CI. Usage:
//   cd tools/provider-probe && ln -sfn /opt/node-tools/node_modules node_modules &&
//   CHROMIUM_PATH=/opt/pw-browsers/chromium node storage.mjs https://claude.ai/ [more urls] [--idle=15]; rm node_modules
import { chromium } from 'playwright';
import { mkdtempSync, readdirSync, lstatSync, rmSync } from 'fs';
import { tmpdir } from 'os';
import path from 'path';

const urls = process.argv.slice(2).filter(a => !a.startsWith('--'));
const idleArg = process.argv.find(a => a.startsWith('--idle='));
const idleMs = (idleArg ? Math.max(0, parseFloat(idleArg.slice(7)) || 0) : 15) * 1000;
if (!urls.length) { console.error('usage: node storage.mjs <url> [url…] [--idle=15]'); process.exit(2); }
const UA = 'Mozilla/5.0 (Linux; Android 14; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36';
const proxy = process.env.HTTPS_PROXY ? { server: process.env.HTTPS_PROXY } : undefined;

/** Bytes of all files under p (links not followed; 0 if missing). */
function du(p) {
  let s;
  try { s = lstatSync(p); } catch { return 0; }
  if (s.isFile()) return s.size;
  if (!s.isDirectory()) return 0;
  return readdirSync(p).reduce((t, n) => t + du(path.join(p, n)), 0);
}

/** Groups the profile's folders the way WebView splits them between the cache folder and app_webview/. */
function measure(dir) {
  const d = path.join(dir, 'Default');
  const http = du(path.join(d, 'Cache'));
  const js = du(path.join(d, 'Code Cache', 'js'));
  const wasm = du(path.join(d, 'Code Cache', 'wasm'));
  const cacheNames = new Set(['Cache', 'Code Cache', 'GPUCache', 'DawnGraphiteCache', 'DawnWebGPUCache']);
  const site = {};
  let names = [];
  try { names = readdirSync(d); } catch { /* no profile */ }
  for (const n of names) {
    if (cacheNames.has(n)) continue;
    const b = du(path.join(d, n));
    if (b >= 64 * 1024) site[n] = b; // only parts that matter; the rest is summed below
  }
  const siteTotal = names.filter(n => !cacheNames.has(n)).reduce((t, n) => t + du(path.join(d, n)), 0);
  return { http, js, wasm, siteTotal, site };
}

async function open(dir) {
  return chromium.launchPersistentContext(dir, {
    ...(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {}), proxy,
    ignoreHTTPSErrors: !!proxy, userAgent: UA, viewport: { width: 412, height: 915 }, isMobile: true, hasTouch: true,
  });
}

const mb = b => (b / 1048576).toFixed(1);
const fmt = m => `HTTP ${mb(m.http)} | JS code ${mb(m.js)} | WASM ${mb(m.wasm)} | site data ${mb(m.siteTotal)} MB` +
  (Object.keys(m.site).length ? '  [' + Object.entries(m.site).sort((a, b) => b[1] - a[1])
    .map(([k, v]) => `${k} ${mb(v)}`).join(', ') + ']' : '');

for (const url of urls) {
  const dir = mkdtempSync(path.join(tmpdir(), 'storage-probe-'));
  try {
    // 1. visit
    let ctx = await open(dir);
    let page = ctx.pages()[0] || await ctx.newPage();
    let blocked = '';
    try {
      const resp = await page.goto(url, { waitUntil: 'networkidle', timeout: 60000 });
      if (resp && resp.status() >= 400) blocked = ` (HTTP ${resp.status()}: the site refused the sandbox)`;
    } catch (e) { blocked = ` (load: ${e.message.split('\n')[0]})`; }
    await page.waitForTimeout(idleMs);
    const sw = await page.evaluate(async () => navigator.serviceWorker
      ? (await navigator.serviceWorker.getRegistrations()).map(r => r.scope) : []).catch(() => []);
    const cookies1 = (await ctx.cookies()).length;
    await ctx.close();
    const m1 = measure(dir);
    console.log(`\n${url}${blocked}\n  service workers: ${sw.length ? sw.join(' ') : 'none'}; cookies: ${cookies1}`);
    console.log('  1 after visit       ' + fmt(m1));

    // 2. clear the caches only (= WebView clearCache(true): HTTP + code caches)
    ctx = await open(dir);
    page = ctx.pages()[0] || await ctx.newPage();
    let cdp = await ctx.newCDPSession(page);
    await cdp.send('Network.enable');
    await cdp.send('Network.clearBrowserCache');
    // The code cache has no CDP command of its own; Storage.clearDataForOrigin 'cache_storage' is the SW cache, so
    // the JS/WASM code caches are cleared via the 'all' origin-less browsing-data path only: delete the folders while
    // the browser is closed instead (what Chromium's DATA_TYPE_CACHE removal ends with).
    await ctx.close();
    rmSync(path.join(dir, 'Default', 'Code Cache'), { recursive: true, force: true });
    const m2 = measure(dir);
    console.log('  2 after Clear cache ' + fmt(m2));

    // 3. keep cookies, delete everything else
    ctx = await open(dir);
    page = ctx.pages()[0] || await ctx.newPage();
    cdp = await ctx.newCDPSession(page);
    const saved = await ctx.cookies();
    const { usageBreakdown } = await cdp.send('Storage.getUsageAndQuota', { origin: new URL(url).origin })
      .catch(() => ({ usageBreakdown: [] }));
    await cdp.send('Storage.clearDataForOrigin', { origin: '*', storageTypes: 'all' }).catch(() => {});
    for (const o of new Set([new URL(url).origin, ...saved.map(c => 'https://' + c.domain.replace(/^\./, ''))])) {
      await cdp.send('Storage.clearDataForOrigin', { origin: o, storageTypes: 'all' }).catch(() => {});
    }
    await cdp.send('Network.enable');
    await cdp.send('Network.clearBrowserCache');
    await ctx.clearCookies();
    await ctx.addCookies(saved);
    const restored = (await ctx.cookies()).length;
    await ctx.close();
    rmSync(path.join(dir, 'Default', 'Code Cache'), { recursive: true, force: true });
    const m3 = measure(dir);
    console.log('  3 after keep-login  ' + fmt(m3) + `; cookies ${saved.length} → ${restored}`);
    const used = (usageBreakdown || []).filter(u => u.usage > 0).map(u => `${u.storageType} ${mb(u.usage)}`).join(', ');
    if (used) console.log(`  origin storage before step 3 (Chromium's own count): ${used} MB`);
  } catch (e) {
    console.log(`\n${url}\n  failed: ${e.message.split('\n')[0]}`);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}
