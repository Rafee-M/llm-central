// Cache probe (providers.md §4.1, summary.md 5.19): how much disk cache a chat site really needs, and how much a warm
// cache speeds it up. For each URL, in a FRESH browser profile (like a new account container):
//   cold  = first visit, empty cache;
//   warm  = the browser closed and reopened (memory cache gone, disk cache kept), the same page again;
//   sizes = what the visit left on disk: HTTP cache, JS code cache, WASM code cache (the three parts of WebView's cache
//           folder), plus service-worker storage (WebView keeps that with the logins, not in the cache folder).
// Phone-like conditions by default: CPU 4× slower, network 9 Mbit/s down / 60 ms round trip (cache hits aren't slowed).
// "ready" = the message box is visible (textarea / contenteditable), else the load event.
// Development only (live sites; some refuse automated browsers); not part of `npm run check` or CI. Usage in the sandbox:
//   cd tools/provider-probe && ln -sfn /opt/node-tools/node_modules node_modules &&
//   CHROMIUM_PATH=/opt/pw-browsers/chromium node cache.mjs https://duck.ai/ [more urls] [--warm=2] [--fast]; rm node_modules
import { chromium } from 'playwright';
import { mkdtempSync, readdirSync, lstatSync, rmSync } from 'fs';
import { tmpdir } from 'os';
import path from 'path';

const urls = process.argv.slice(2).filter(a => !a.startsWith('--'));
const warmArg = process.argv.find(a => a.startsWith('--warm='));
const warmRuns = warmArg ? Math.max(1, parseInt(warmArg.slice(7), 10) || 2) : 2;
const fast = process.argv.includes('--fast'); // no throttling (the sandbox's own network and CPU)
if (!urls.length) { console.error('usage: node cache.mjs <url> [url…] [--warm=2] [--fast]'); process.exit(2); }
const UA = 'Mozilla/5.0 (Linux; Android 14; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36';
const proxy = process.env.HTTPS_PROXY ? { server: process.env.HTTPS_PROXY } : undefined;
const READY = 'textarea, [contenteditable="true"], div.ql-editor';

/** Bytes of all files under dir (links not followed; 0 if missing). */
function du(dir) {
  let total = 0;
  let names;
  try { names = readdirSync(dir); } catch { return 0; }
  for (const n of names) {
    const p = path.join(dir, n);
    const s = lstatSync(p);
    total += s.isDirectory() ? du(p) : (s.isFile() ? s.size : 0);
  }
  return total;
}

/** One visit in the profile folder `dir`: timings, network vs cache bytes, bytes by resource type. */
async function visit(dir, url) {
  const context = await chromium.launchPersistentContext(dir, {
    ...(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {}), proxy,
    ignoreHTTPSErrors: !!proxy, userAgent: UA, viewport: { width: 412, height: 915 }, isMobile: true, hasTouch: true,
  });
  const page = context.pages()[0] || await context.newPage();
  const cdp = await context.newCDPSession(page);
  await cdp.send('Network.enable');
  if (!fast) {
    await cdp.send('Network.emulateNetworkConditions', { offline: false, latency: 60,
      downloadThroughput: 9e6 / 8, uploadThroughput: 3e6 / 8 });
    await cdp.send('Emulation.setCPUThrottlingRate', { rate: 4 });
  }
  const req = new Map(); // requestId → { type, cached }
  const out = { net: 0, netCount: 0, cachedCount: 0, swCount: 0, byType: {} };
  cdp.on('Network.responseReceived', e => {
    req.set(e.requestId, { type: e.type, cached: e.response.fromDiskCache || e.response.fromPrefetchCache,
      sw: e.response.fromServiceWorker });
  });
  cdp.on('Network.loadingFinished', e => {
    const r = req.get(e.requestId);
    if (!r) return;
    if (r.cached) out.cachedCount++;
    else if (r.sw) out.swCount++;
    else {
      out.net += e.encodedDataLength; out.netCount++;
      out.byType[r.type] = (out.byType[r.type] || 0) + e.encodedDataLength;
    }
  });
  const t0 = Date.now();
  let error = null;
  try { await page.goto(url, { waitUntil: 'load', timeout: 90000 }); } catch (e) { error = e.message.split('\n')[0]; }
  out.load = Date.now() - t0;
  try { await page.waitForSelector(READY, { state: 'visible', timeout: 30000 }); out.ready = Date.now() - t0; }
  catch { out.ready = null; }
  // Give lazy parts (fonts, chunks fetched after start) time to arrive, so the cache holds a full visit.
  await page.waitForTimeout(8000);
  out.finalUrl = page.url();
  out.error = error;
  await context.close();
  return out;
}

const kb = b => Math.round(b / 1024);
const median = a => { const s = a.filter(x => x != null).sort((x, y) => x - y); return s.length ? s[s.length >> 1] : null; };

for (const url of urls) {
  const dir = mkdtempSync(path.join(tmpdir(), 'cacheprobe-'));
  try {
    const cold = await visit(dir, url);
    const d = path.join(dir, 'Default');
    const sizes = {
      http: du(path.join(d, 'Cache')), js: du(path.join(d, 'Code Cache', 'js')),
      wasm: du(path.join(d, 'Code Cache', 'wasm')), sw: du(path.join(d, 'Service Worker')),
    };
    const warm = [];
    for (let i = 0; i < warmRuns; i++) warm.push(await visit(dir, url));
    const after = { http: du(path.join(d, 'Cache')), js: du(path.join(d, 'Code Cache', 'js')) };
    console.log(JSON.stringify({
      url, finalUrl: cold.finalUrl, error: cold.error,
      cold: { load: cold.load, ready: cold.ready, netKB: kb(cold.net), requests: cold.netCount,
        byTypeKB: Object.fromEntries(Object.entries(cold.byType).map(([k, v]) => [k, kb(v)])) },
      warm: { load: median(warm.map(w => w.load)), ready: median(warm.map(w => w.ready)),
        netKB: median(warm.map(w => kb(w.net))), netRequests: median(warm.map(w => w.netCount)),
        fromCache: median(warm.map(w => w.cachedCount)), fromSW: median(warm.map(w => w.swCount)) },
      diskKB: { http: kb(sizes.http), jsCode: kb(sizes.js), wasmCode: kb(sizes.wasm), serviceWorker: kb(sizes.sw),
        httpAfterWarm: kb(after.http), jsCodeAfterWarm: kb(after.js) },
    }));
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}
