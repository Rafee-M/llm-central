// Settings → Accounts → Manage accounts, a one-account provider (Brave Search, owner 2026-11-06; AccountStore.canAdd):
// while it has its account, its header says "1 account" and has NO ➕ (a greyed button with no reason is confusing);
// once that account is removed, the ➕ comes back so it can be added again. A provider with several accounts keeps its
// ➕. The app's answer ("single", "canAdd" from AndroidAccounts) decides; the page only draws it.
// Run: node settings-single-account.mjs (or npm run check). Exit code 0 = pass. SCREENSHOT=/path.png saves the screen.
import { launch, pageUrl } from './common.mjs';

const b = await launch();
const p = await b.newPage({ viewport: { width: 412, height: 915 } });
const errors = []; p.on('pageerror', e => errors.push(String(e)));
await p.addInitScript(() => {
  const noop = () => {};
  const data = {
    multiAccount: true, current: 'duck', defaults: {},
    providers: [
      { id: 'duck', name: 'duck.ai', badge: 'D', color: '#DE5833', canAdd: false, single: true, accounts: [{ id: 'duck', name: 'duck.ai', visible: true }] },
      { id: 'chatgpt', name: 'ChatGPT', badge: 'G', color: '#10A37F', canAdd: true, single: false, accounts: [
        { id: 'chatgpt', name: 'ChatGPT', visible: true }] },
      { id: 'brave', name: 'Brave Search', badge: 'B', color: '#FF4000', canAdd: false, single: true, accounts: [
        { id: 'brave', name: 'Brave Search', visible: true }] }]
  };
  window.__setBraveAccounts = list => { data.providers[2].accounts = list; data.providers[2].canAdd = list.length === 0; };
  const json = () => JSON.stringify(Object.assign({}, data, { order: data.providers.flatMap(p => p.accounts).map(a => a.id) }));
  window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify({ max_live_tabs: 3 }) }, { get: (t, k) => t[k] || noop });
  window.AndroidAccounts = new Proxy({ getAccountsJson: json }, { get: (t, k) => t[k] || (() => '{}') });
  window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
  window.AndroidStorage = new Proxy({}, { get: () => noop });
});
await p.goto(pageUrl('settings.html'));
await p.waitForTimeout(300);
await p.click('#manageRow');
await p.waitForTimeout(300);
const headers = () => p.evaluate(() => [...document.querySelectorAll('#accountGroups .group')].map(g => {
  const head = g.querySelector('.row');
  const add = head.querySelector('button[aria-label^="Add "]');
  return { title: head.querySelector('.title').textContent, sub: (head.querySelector('.sub') || {}).textContent || null,
    add: add ? (add.disabled ? 'disabled' : 'enabled') : 'none' };
}));
const withAccount = await headers();
if (process.env.SCREENSHOT) await p.screenshot({ path: process.env.SCREENSHOT });
// The account is removed: the app answers canAdd = true; the page redraws from that answer.
await p.evaluate(() => { window.__setBraveAccounts([]); renderAccounts(JSON.parse(AndroidAccounts.getAccountsJson())); });
const without = await headers();
await b.close();
const brave1 = withAccount.find(h => h.title === 'Brave Search'), brave0 = without.find(h => h.title === 'Brave Search');
const gpt = withAccount.find(h => h.title === 'ChatGPT');
console.log(JSON.stringify({ withAccount, without, errors }, null, 1));
const ok = errors.length === 0
  && brave1.add === 'none' && brave1.sub === '1 account'
  && brave0.add === 'enabled' && brave0.sub === 'No accounts'
  && gpt.add === 'enabled';
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
