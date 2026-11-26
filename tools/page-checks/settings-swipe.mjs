// Settings page (settings.html), 2026-11-26: Behaviour → "Swipe to switch accounts" (ui/BarSwipe) is ON when the app
// sends no value (missing = on) or true, off when it sends false; one tap calls AndroidSettings.setSwipeSwitchAccounts
// once with the new value (and nothing else saves it); the switch is named by its title for screen readers.
// Run: node settings-swipe.mjs   (or all checks: npm run check). Exit code 0 = pass.
// Optional: SCREENSHOT=/path.png saves the Behaviour section.
import { launch, pageUrl } from './common.mjs';
const b = await launch();
async function state(value, tap) {
  const p = await b.newPage({ viewport: { width: 412, height: 915 } });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(v => {
    const s = { max_live_tabs: 3, block_trackers: true }; if (v !== undefined) s.swipe_switch_accounts = v;
    const noop = () => {};
    window.__calls = []; window.__saved = [];
    window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify(s),
      setSwipeSwitchAccounts: on => window.__calls.push(on),
      saveSettingsAuto: json => window.__saved.push(json) }, { get: (t, k) => t[k] || noop });
    window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify({ accounts: [], providers: [], defaults: {}, order: [] }) }, { get: (t, k) => t[k] || (() => '{}') });
    window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
    window.AndroidStorage = new Proxy({}, { get: noop => () => {} });
  }, value);
  await p.goto(pageUrl('settings.html'));
  await p.waitForTimeout(400);
  const sw = p.getByRole('switch', { name: 'Swipe to switch accounts' });
  const named = await sw.count() === 1;
  const before = named ? await sw.isChecked() : null;
  if (tap && named) {
    await sw.scrollIntoViewIfNeeded();
    await p.locator('label:has(#swipe_switch_accounts)').click();
    if (process.env.SCREENSHOT) await p.locator('#behaviour, section:has(#swipe_switch_accounts)').first().screenshot({ path: process.env.SCREENSHOT });
  }
  const calls = await p.evaluate(() => window.__calls);
  const savedWithIt = await p.evaluate(() => window.__saved.some(j => j.includes('swipe_switch_accounts')));
  await p.close();
  return { named, on: before, calls, savedWithIt, errors };
}
const missing = await state(undefined, true), off = await state(false), on = await state(true);
await b.close();
console.log(JSON.stringify({ missing, off, on }));
const ok = missing.named && missing.on === true && JSON.stringify(missing.calls) === '[false]' && !missing.savedWithIt
  && off.on === false && on.on === true && off.calls.length === 0 && on.calls.length === 0
  && [missing, off, on].every(x => x.errors.length === 0);
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
