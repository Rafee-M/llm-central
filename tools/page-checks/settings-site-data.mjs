// Settings page (settings.html), 2026-12-02: Data & tools → "Delete site data, keep logins" (storage/SiteDataCleaner via
// AndroidStorage.canDeleteSiteData / deleteSiteData → window.onSiteDataDeleted(accounts)).
//   1. the row shows only when the app says the phone's WebView can do it (missing method or false = hidden);
//   2. a tap asks first (warning names duck.ai, Venice, sign-in); Cancel sends nothing; Delete sends exactly one
//      request, and a second tap while it runs sends none;
//   3. the app's answer shows "Site data deleted for 2 accounts." / "No account has site data yet.".
// Run: node settings-site-data.mjs   (or all checks: npm run check). Exit code 0 = pass.
// Optional: SCREENSHOT=/path.png saves the warning dialog.
import { launch, pageUrl } from './common.mjs';

const b = await launch();
async function open(can) {
  const p = await b.newPage({ viewport: { width: 412, height: 915 } });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(can => {
    const noop = () => {};
    window.__deletes = 0;
    window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify({ max_live_tabs: 3 }) }, { get: (t, k) => t[k] || noop });
    window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify({ accounts: [], providers: [], defaults: {}, order: [] }) }, { get: (t, k) => t[k] || (() => '{}') });
    window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
    const store = { measureCache: noop, clearCache: noop, measureStorage: noop, deleteSiteData: () => window.__deletes++ };
    if (can !== undefined) store.canDeleteSiteData = () => can;
    window.AndroidStorage = store;
  }, can);
  await p.goto(pageUrl('settings.html'));
  return { p, errors };
}

const out = {};
for (const [name, can] of [['missing', undefined], ['no', false]]) {
  const { p, errors } = await open(can);
  out[name] = { hidden: await p.locator('#siteDataRow').isHidden(), errors };
  await p.close();
}

const { p, errors } = await open(true);
const row = p.locator('#siteDataRow');
out.yes = { hidden: await row.isHidden(), errors };
await row.scrollIntoViewIfNeeded();
await row.click();
const dlg = p.getByRole('dialog', { name: 'Delete site data?' });
out.yes.dialog = await dlg.count();
out.yes.text = out.yes.dialog ? await dlg.textContent() : '';
if (process.env.SCREENSHOT) { await p.waitForTimeout(500); await p.screenshot({ path: process.env.SCREENSHOT }); }
await dlg.getByRole('button', { name: 'Cancel' }).click();
out.yes.afterCancel = await p.evaluate(() => window.__deletes);
await row.click();
await p.getByRole('dialog', { name: 'Delete site data?' }).getByRole('button', { name: 'Delete' }).click();
out.yes.afterDelete = await p.evaluate(() => window.__deletes);
await row.click(); // still running: no second dialog, no second request
out.yes.secondDialog = await p.getByRole('dialog', { name: 'Delete site data?' }).count();
await p.evaluate(() => window.onSiteDataDeleted(2));
out.yes.snack2 = await p.locator('#snackbar').textContent();
await p.evaluate(() => window.onSiteDataDeleted(0));
out.yes.snack0 = await p.locator('#snackbar').textContent();
await p.close();
await b.close();
console.log(JSON.stringify(out, null, 1));

const t = out.yes.text;
const ok = out.missing.hidden && out.no.hidden && !out.yes.hidden && out.yes.dialog === 1
  && /except duck\.ai/.test(t) && /Venice/.test(t) && /sign in again/.test(t) && /keeps the login cookies/.test(t)
  && out.yes.afterCancel === 0 && out.yes.afterDelete === 1 && out.yes.secondDialog === 0
  && out.yes.snack2 === 'Site data deleted for 2 accounts.' && out.yes.snack0 === 'No account has site data yet.'
  && [out.missing, out.no, out.yes].every(x => x.errors.length === 0);
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
