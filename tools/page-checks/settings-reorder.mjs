// Drag-to-reorder in Settings (assets/lib/reorder.js, shared with intro.html since 2026-11-06).
//  1. Re-order accounts: dragging the first account below the second sends the new order once (reorderAccounts);
//     ↓ on a focused handle moves one place; Back during a drag cancels it (nothing sent, rows back in place).
//  2. Manage accounts (2026-11-06): each provider has a drag handle; dragging a provider group (groups have different
//     heights) sends the new PROVIDER order once (reorderProviders) and the groups are redrawn in that order; the
//     account order (reorderAccounts) is never touched by it; ↑ on a focused handle moves one place.
// Run: node settings-reorder.mjs (or npm run check). Exit code 0 = pass. SCREENSHOT=/path.png saves Manage accounts.
import { launch, pageUrl } from './common.mjs';

const b = await launch();
const p = await b.newPage({ viewport: { width: 412, height: 915 } });
const errors = []; p.on('pageerror', e => errors.push(String(e)));
await p.addInitScript(() => {
  const noop = () => {};
  const P = (id, name, color, single, accounts) => ({ id, name, badge: name[0], color, canAdd: !single, single, accounts });
  const data = { multiAccount: true, current: 'duck', defaults: {}, providers: [
    P('duck', 'duck.ai', '#DE5833', true, [{ id: 'duck', name: 'duck.ai', visible: true }]),
    P('chatgpt', 'ChatGPT', '#10A37F', false, [{ id: 'chatgpt', name: 'ChatGPT', visible: true }, { id: 'chatgpt-2', name: 'Work', visible: true }]),
    P('claude', 'Claude', '#D97757', false, [{ id: 'claude', name: 'Claude', visible: true }]),
    P('lumo', 'Lumo', '#6D4AFF', false, [])] };
  let order = ['duck', 'chatgpt', 'chatgpt-2', 'claude'];
  window.__calls = [];
  const json = () => JSON.stringify(Object.assign({}, data, { order }));
  window.AndroidSettings = new Proxy({ getSettingsJson: () => '{}' }, { get: (t, k) => t[k] || noop });
  window.AndroidAccounts = new Proxy({
    getAccountsJson: json,
    reorderAccounts: ids => { window.__calls.push(['accounts', JSON.parse(ids)]); order = JSON.parse(ids); return json(); },
    reorderProviders: ids => { window.__calls.push(['providers', JSON.parse(ids)]);
      const want = JSON.parse(ids); data.providers.sort((a, b) => want.indexOf(a.id) - want.indexOf(b.id)); return json(); }
  }, { get: (t, k) => t[k] || (() => '{}') });
  window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
  window.AndroidStorage = new Proxy({}, { get: () => noop });
});
await p.goto(pageUrl('settings.html'));
await p.waitForTimeout(300);

async function dragHandle(selector, dy, release = true) {
  const box = await p.locator(selector).boundingBox();
  const x = box.x + box.width / 2, y = box.y + box.height / 2;
  await p.mouse.move(x, y); await p.mouse.down();
  for (let i = 1; i <= 8; i++) { await p.mouse.move(x, y + dy * i / 8); await p.waitForTimeout(16); }
  if (release) await p.mouse.up();
}
const calls = () => p.evaluate(() => window.__calls.splice(0));

// 1. Re-order accounts
await p.click('#reorderRow'); await p.waitForTimeout(200);
await dragHandle('#reorderList [data-id="duck"] .drag-handle', 80);
await p.waitForTimeout(100);
const accDrag = await calls();
await p.focus('#reorderList [data-id="chatgpt-2"] .drag-handle'); await p.keyboard.press('ArrowDown'); await p.waitForTimeout(100);
const accKey = await calls();
await dragHandle('#reorderList [data-id="chatgpt"] .drag-handle', 120, false);
const backDuring = await p.evaluate(() => window.handleBack());
await p.mouse.up(); await p.waitForTimeout(100);
const accCancel = { calls: await calls(), backDuring, transforms: await p.evaluate(() => [...document.querySelectorAll('#reorderList > *')].map(r => r.style.transform).join('')) };
await p.evaluate(() => window.handleBack()); await p.waitForTimeout(100);

// 2. Manage accounts: provider groups
await p.click('#manageRow'); await p.waitForTimeout(200);
const groups = () => p.evaluate(() => [...document.querySelectorAll('#accountGroups > .group')].map(g => g.dataset.id));
const before = await groups();
const handles = await p.evaluate(() => [...document.querySelectorAll('#accountGroups > .group')].map(g => !!g.querySelector('.drag-handle')));
// drag ChatGPT's group (two accounts, taller) below Claude's
// (its middle must pass Claude's middle: half of each group + the 12 px between them, plus a little)
const gptBox = await p.locator('#accountGroups > .group[data-id="chatgpt"]').boundingBox();
const claudeBox = await p.locator('#accountGroups > .group[data-id="claude"]').boundingBox();
await dragHandle('#accountGroups > .group[data-id="chatgpt"] .drag-handle', gptBox.height / 2 + 12 + claudeBox.height / 2 + 20);
await p.waitForTimeout(150);
const provDrag = await calls();
const afterDrag = await groups();
await p.focus('#accountGroups > .group[data-id="lumo"] .drag-handle'); await p.keyboard.press('ArrowUp'); await p.waitForTimeout(100);
const provKey = await calls();
const afterKey = await groups();
if (process.env.SCREENSHOT) await p.screenshot({ path: process.env.SCREENSHOT, fullPage: true });
await b.close();

const out = { accDrag, accKey, accCancel, before, handles, provDrag, afterDrag, provKey, afterKey, errors };
console.log(JSON.stringify(out, null, 1));
const eq = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const ok = errors.length === 0
  && eq(accDrag, [['accounts', ['chatgpt', 'duck', 'chatgpt-2', 'claude']]])
  && eq(accKey, [['accounts', ['chatgpt', 'duck', 'claude', 'chatgpt-2']]])
  && accCancel.backDuring === true && accCancel.calls.length === 0 && accCancel.transforms === ''
  && eq(before, ['duck', 'chatgpt', 'claude', 'lumo']) && handles.every(Boolean)
  && eq(provDrag, [['providers', ['duck', 'claude', 'chatgpt', 'lumo']]]) && eq(afterDrag, ['duck', 'claude', 'chatgpt', 'lumo'])
  && eq(provKey, [['providers', ['duck', 'claude', 'lumo', 'chatgpt']]]) && eq(afterKey, ['duck', 'claude', 'lumo', 'chatgpt']);
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
