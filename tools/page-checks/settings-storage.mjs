// Settings page (settings.html), 2026-12-02: Data & tools → "Storage used" (storage/StorageReport via
// AndroidStorage.measureStorage → window.onStorageReport(jsonText)).
//   1. the row shows the total once the app answers; a tap opens a dialog with one line per part, sites biggest
//      first as the app sent them, account names shown as plain text (never as HTML), empty parts left out except
//      the cache (0 KB proves a clear worked);
//   2. a tap before the first answer shows "Measuring…" and opens the dialog when the answer arrives;
//   3. a broken answer changes nothing and throws nothing; an app without measureStorage hides the row.
// Run: node settings-storage.mjs   (or all checks: npm run check). Exit code 0 = pass.
// Optional: SCREENSHOT=/path.png saves the open dialog.
import { launch, pageUrl } from './common.mjs';

const REPORT = { total: 34603008, cache: 0, webview: 1572864, app: 51200, other: 0,
  sites: [{ label: 'Claude', bytes: 29360128 }, { label: '<b>Work</b> (ChatGPT)', bytes: 2097152 },
          { label: "duck.ai and the app's own pages", bytes: 1521664 }] };

const b = await launch();
async function run({ answer, delay = 0, withMeasure = true, tapEarly = false }) {
  const p = await b.newPage({ viewport: { width: 412, height: 915 } });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(({ answer, delay, withMeasure }) => {
    const noop = () => {};
    window.__measures = 0;
    window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify({ max_live_tabs: 3 }) }, { get: (t, k) => t[k] || noop });
    window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify({ accounts: [], providers: [], defaults: {}, order: [] }) }, { get: (t, k) => t[k] || (() => '{}') });
    window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
    const store = { measureCache: noop, clearCache: noop };
    if (withMeasure) store.measureStorage = () => {
      window.__measures++;
      // Like the app: the answer comes later, as JSON text (JSONObject.quote → a JS string).
      setTimeout(() => window.onStorageReport && window.onStorageReport(answer), delay);
    };
    window.AndroidStorage = store;
  }, { answer, delay, withMeasure });
  await p.goto(pageUrl('settings.html'));
  const row = p.locator('#storageRow');
  const out = { errors };
  out.hidden = await row.isHidden();
  if (!out.hidden) {
    await row.scrollIntoViewIfNeeded();
    if (tapEarly) { await row.click(); out.measuring = await p.locator('#storageTotal').textContent(); }
    await p.waitForTimeout(delay + 300);
    if (!tapEarly) await row.click();
    await p.waitForTimeout(200);
    out.sub = await p.locator('#storageTotal').textContent();
    const dlg = p.getByRole('dialog', { name: 'Storage used' });
    out.dialog = await dlg.count();
    if (out.dialog) {
      out.lines = await dlg.locator('ul.sizes li').evaluateAll(ls => ls.map(l => [...l.children].map(c => c.textContent)));
      out.injected = await dlg.locator('ul.sizes b').count();
      if (process.env.SCREENSHOT) await p.screenshot({ path: process.env.SCREENSHOT });
    }
    out.measures = await p.evaluate(() => window.__measures);
  }
  await p.close();
  return out;
}

const normal = await run({ answer: JSON.stringify(REPORT) });
const early = await run({ answer: JSON.stringify(REPORT), delay: 600, tapEarly: true });
const broken = await run({ answer: 'not json' });
const none = await run({ answer: '', withMeasure: false });
await b.close();
console.log(JSON.stringify({ normal, early, broken, none }, null, 1));

const expected = [['Cache (Clear cache empties it)', '0 KB'], ['Site data · Claude', '28 MB'],
  ['Site data · <b>Work</b> (ChatGPT)', '2.0 MB'], ["Site data · duck.ai and the app's own pages", '1.5 MB'],
  ['WebView’s own files', '1.5 MB'], ['Settings and saved chats', '50 KB']];
const ok = !normal.hidden && normal.sub === '33 MB in all · tap for details' && normal.dialog === 1
  && JSON.stringify(normal.lines) === JSON.stringify(expected) && normal.injected === 0
  && early.measuring === 'Measuring…' && early.dialog === 1 && early.lines.length === 6
  && !broken.hidden && broken.dialog === 0 && broken.sub === 'Couldn’t measure. Tap to try again'
  && none.hidden === true
  && [normal, early, broken, none].every(x => x.errors.length === 0);
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
