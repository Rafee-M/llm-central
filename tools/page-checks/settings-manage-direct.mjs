// Settings opened at "#manage" (2026-11-26: a long-press on the account chip, MainActivity.setupTopBar →
// openSettings("manage")) shows the Manage accounts screen itself, not the main list; Back (the app calls
// handleBack) returns to the main Settings list and answers true (Settings stays open); a second Back answers false
// (the app closes Settings). Opened without a section, the main list shows as before.
// Run: node settings-manage-direct.mjs (or npm run check). Exit code 0 = pass. SCREENSHOT=/path.png saves the screen.
import { launch, pageUrl } from './common.mjs';

const b = await launch();
async function open(hash) {
  const p = await b.newPage({ viewport: { width: 412, height: 915 } });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(() => {
    const noop = () => {};
    const data = { multiAccount: true, current: 'duck', defaults: {}, order: ['duck'],
      providers: [{ id: 'duck', name: 'duck.ai', badge: 'D', color: '#DE5833', canAdd: false,
        accounts: [{ id: 'duck', name: 'duck.ai', visible: true }] }] };
    window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify({ max_live_tabs: 3 }) }, { get: (t, k) => t[k] || noop });
    window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify(data) }, { get: (t, k) => t[k] || (() => '{}') });
    window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
    window.AndroidStorage = new Proxy({}, { get: () => () => {} });
  });
  await p.goto(pageUrl('settings.html') + hash);
  await p.waitForTimeout(400);
  return { p, errors };
}
const shown = p => p.evaluate(() => ({ manage: !document.getElementById('manageView').hidden,
  main: !document.getElementById('mainView').hidden }));
const r = {};
{
  const { p, errors } = await open('#manage');
  r.atStart = await shown(p);
  if (process.env.SCREENSHOT) await p.screenshot({ path: process.env.SCREENSHOT });
  r.firstBack = await p.evaluate(() => window.handleBack());
  r.afterBack = await shown(p);
  r.secondBack = await p.evaluate(() => window.handleBack());
  r.errors = errors;
  await p.close();
}
{
  const { p, errors } = await open('');
  r.plain = await shown(p);
  r.errors = r.errors.concat(errors);
  await p.close();
}
await b.close();
console.log(JSON.stringify(r));
const ok = r.atStart.manage && !r.atStart.main && r.firstBack === true && r.afterBack.main && !r.afterBack.manage
  && r.secondBack === false && r.plain.main && !r.plain.manage && r.errors.length === 0;
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
