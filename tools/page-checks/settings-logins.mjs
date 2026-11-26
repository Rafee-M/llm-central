// Settings page (settings.html), Backup → "Export setup and logins" and importing a locked file (2026-11-14), with
// stand-in bridges. Checks: the key from the app is shown as 16 groups; Export stays off until "I have saved the key"
// (ticked by hand or by a successful password-manager save); closing the prompt any other way tells the app to forget
// the key; a phone that can't export logins only gets a message; a locked file asks for the key, a wrong key keeps
// the prompt with the app's message, the right one (onSetupFile) goes on to the usual two prompts, which then talk
// about logins; cancelling the key prompt cancels the import. Screenshots go to SHOTS (optional).
// Run: node settings-logins.mjs   (or all checks: npm run check). Exit code 0 = pass.
import { launch, pageUrl } from './common.mjs';
const b = await launch();
const p = await b.newPage({ viewport: { width: 412, height: 915 } });
const errors = []; p.on('pageerror', e => errors.push(String(e)));
const KEY = 'GXS2 ZBUQ A#P= 87MG Q2C7 PBGD FQAS 7G2X XUNN CWXD 7FND =5#6 KSCJ #3MK 1X9K 61J9';
await p.addInitScript((key) => {
  window.calls = [];
  window.canExportLogins = true;
  const rec = (name) => (...args) => { window.calls.push([name, ...args]); return '{}'; };
  window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify({ max_live_tabs: 3 }) },
    { get: (t, k) => t[k] || rec('S.' + String(k)) });
  window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify({ accounts: [], providers: [], defaults: {}, order: [] }) },
    { get: (t, k) => t[k] || (() => '{}') });
  window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
  window.AndroidStorage = new Proxy({}, { get: () => () => {} });
  window.AndroidBackup = new Proxy({
    newLoginKey: () => { window.calls.push(['BK.newLoginKey']); return window.canExportLogins ? key : ''; },
    hasKeyVault: () => true,
  }, { get: (t, k) => t[k] || rec('BK.' + String(k)) });
}, KEY);
await p.goto(pageUrl('settings.html'));
await p.waitForTimeout(300);
const called = (name) => p.evaluate(n => window.calls.filter(c => c[0] === n), name);
const snackText = () => p.evaluate(() => document.getElementById('snackbar').textContent);
const dialogTitle = () => p.evaluate(() => { const d = [...document.querySelectorAll('.dialog h2')].pop(); return d ? d.textContent : null; });
const exportOff = () => p.evaluate(() => document.querySelector('.dialog .actions button:last-child').disabled);
const r = {};

// ---- Export: the key prompt
await p.click('#exportLoginsRow');
await p.waitForTimeout(250);
r.keyTitle = await dialogTitle();
r.groups = await p.evaluate(() => [...document.querySelectorAll('#loginKey span')].map(s => s.textContent).join(' '));
r.exportOffAtFirst = await exportOff();
await p.click('#copyKey');
r.copyCalled = (await called('BK.copyLoginKey')).length === 1;
r.copyStatus = await p.evaluate(() => document.getElementById('keyStatus').textContent);
r.stillOffAfterCopy = await exportOff(); // copying alone isn't "saved": the user ticks the box
await p.click('#saveKey');
r.saveCalled = (await called('BK.saveLoginKey')).length === 1;
await p.evaluate(() => onLoginKeySaved(JSON.stringify({ ok: false, message: 'Not saved.' })));
r.offAfterFailedSave = await exportOff();
await p.evaluate(() => onLoginKeySaved(JSON.stringify({ ok: true, message: 'Key saved to your password manager.' })));
r.onAfterSave = !(await exportOff());
if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/logins-key.png' });
await p.click('.dialog .actions button:last-child'); // Export
r.exportCalled = (await called('BK.exportLogins')).length === 1;
r.keyKeptForExport = (await called('BK.cancelLoginExport')).length === 0;
r.closedAfterExport = (await dialogTitle()) === null;

// Closing the prompt with Back forgets the key
await p.click('#exportLoginsRow');
await p.waitForTimeout(250);
await p.evaluate(() => window.handleBack());
r.backForgetsKey = (await called('BK.cancelLoginExport')).length === 1;
// ... and so does Cancel, after ticking the box by hand
await p.click('#exportLoginsRow');
await p.waitForTimeout(250);
await p.click('#keySaved');
r.onAfterTick = !(await exportOff());
await p.click('.dialog .actions button:first-child');
r.cancelForgetsKey = (await called('BK.cancelLoginExport')).length === 2;

// A phone that can't export logins: a message, no prompt
await p.evaluate(() => { window.canExportLogins = false; });
await p.click('#exportLoginsRow');
r.noKeySnack = (await snackText()).includes('newer Android System WebView');
r.noKeyNoDialog = (await dialogTitle()) === null;

// ---- Import: a locked file
await p.evaluate(() => onLoginsFile(JSON.stringify({ ok: true })));
await p.waitForTimeout(250);
r.askTitle = await dialogTitle();
await p.fill('#loginKeyField', 'wrong key');
await p.click('.dialog .actions button:last-child'); // Open
await p.click('.dialog .actions button:last-child', { force: true }); // a second tap while the app checks: ignored
r.openSent = (await called('BK.openLogins')).map(c => c[1]);
r.openOffWhileChecking = await p.evaluate(() => document.querySelector('.dialog .actions button:last-child').disabled);
await p.evaluate(() => onLoginsKey(JSON.stringify({ ok: false, message: 'This key doesn’t open the file (or the file is damaged).' })));
r.openOnAfterWrongKey = await p.evaluate(() => !document.querySelector('.dialog .actions button:last-child').disabled);
r.wrongKeyText = await p.evaluate(() => document.getElementById('keyError').textContent);
r.promptStays = (await dialogTitle()) === 'Enter the key';
await p.click('#fetchKey');
r.fetchCalled = (await called('BK.fetchLoginKey')).length === 1;
await p.evaluate(k => onLoginKeyFetched(JSON.stringify({ ok: true, key: k })), KEY);
r.fetchedIntoField = await p.evaluate(() => document.getElementById('loginKeyField').value);
if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/logins-enter-key.png' });
// The right key: the app answers with the usual summary, now with logins
const summary = { ok: true, app: '2.0.0', exported: '2026-11-14T12:00:00Z', accounts: 3, scripts: 0, skipped: 0, logins: true,
  add: { added: ['Claude · Personal'], alreadyHere: ['ChatGPT'], removed: [], notAdded: 0, scriptsImported: 0, scriptsOff: 0, logins: 1 },
  replace: { added: ['Claude · Personal'], alreadyHere: [], removed: ['Venice'], notAdded: 0, scriptsImported: 0, scriptsOff: 0, logins: 3 } };
const cancelsBefore = (await called('BK.cancelImport')).length;
await p.evaluate(s => onSetupFile(JSON.stringify(s)), summary);
await p.waitForTimeout(250);
r.afterKeyTitle = await dialogTitle();
r.oneDialog = await p.evaluate(() => document.querySelectorAll('.scrim').length);
r.keyPromptNotCancelled = (await called('BK.cancelImport')).length === cancelsBefore;
r.prompt1Text = await p.evaluate(() => document.querySelector('.dialog').textContent);
await p.click('.dialog .actions button:nth-child(2)'); // Next (Add)
await p.waitForTimeout(250);
r.addItems = await p.evaluate(() => [...document.querySelectorAll('.dialog li')].map(li => li.textContent));
if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/logins-confirm-add.png' });
await p.click('.dialog .actions button:nth-child(1)'); // Back
await p.waitForTimeout(200);
await p.click('.dialog [role=radio]:nth-child(2)');
await p.click('.dialog .actions button:nth-child(2)');
await p.waitForTimeout(250);
r.replaceItems = await p.evaluate(() => [...document.querySelectorAll('.dialog li')].map(li => li.textContent));
await p.evaluate(() => { window.handleBack(); });

// Cancelling the key prompt cancels the import
await p.evaluate(() => onLoginsFile(JSON.stringify({ ok: true })));
await p.waitForTimeout(250);
const before = (await called('BK.cancelImport')).length;
await p.click('.dialog .actions button:first-child');
r.cancelKeyPrompt = (await called('BK.cancelImport')).length === before + 1;
r.overlaysLeft = await p.evaluate(() => document.querySelectorAll('.scrim').length);
await b.close();

console.log(JSON.stringify({ ...r, errors }, null, 1));
const has = (list, text) => list.some(t => t.includes(text));
const ok = r.keyTitle === 'Save your key' && r.groups === KEY && r.exportOffAtFirst && r.copyCalled
  && r.copyStatus.startsWith('Copied') && r.stillOffAfterCopy && r.saveCalled && r.offAfterFailedSave && r.onAfterSave
  && r.exportCalled && r.keyKeptForExport && r.closedAfterExport && r.backForgetsKey && r.onAfterTick && r.cancelForgetsKey
  && r.noKeySnack && r.noKeyNoDialog && r.askTitle === 'Enter the key' && r.openSent.length === 1 && r.openSent[0] === 'wrong key'
  && r.openOffWhileChecking && r.openOnAfterWrongKey
  && r.wrongKeyText.includes('doesn’t open') && r.promptStays && r.fetchCalled && r.fetchedIntoField === KEY
  && r.afterKeyTitle === 'Import setup?' && r.oneDialog === 1 && r.keyPromptNotCancelled
  && r.prompt1Text.includes('all settings and logins') && r.prompt1Text.includes('with their own logins')
  && has(r.addItems, 'Signed in from the file: 1 new account.') && has(r.addItems, 'choose Replace to use the file’s')
  && !has(r.addItems, 'sign in once') && has(r.addItems, 'may still ask you to sign in again')
  && has(r.replaceItems, 'Signed in from the file: 3 accounts.') && has(r.replaceItems, 'with their logins: Venice')
  && r.cancelKeyPrompt && r.overlaysLeft === 0 && errors.length === 0;
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
