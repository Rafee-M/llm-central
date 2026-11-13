// Settings page (settings.html), Backup section (2026-11-08): Export / Import setup with stand-in bridges.
// Checks: the rows call the app; an import shows prompt 1 (Add selected) → prompt 2 with the app's summary → the
// chosen mode is sent; once confirmed the page no longer auto-saves its old values; a bad file only shows a message;
// account names from a file are shown as text, never as HTML. Screenshots of both prompts go to SHOTS (optional).
// Run: node settings-backup.mjs   (or all checks: npm run check). Exit code 0 = pass.
import { launch, pageUrl } from './common.mjs';
const b = await launch();
const p = await b.newPage({ viewport: { width: 412, height: 915 } });
const errors = []; p.on('pageerror', e => errors.push(String(e)));
await p.addInitScript(() => {
  window.calls = [];
  const rec = (name) => (...args) => { window.calls.push([name, ...args]); return '{}'; };
  const s = { max_live_tabs: 3, block_trackers: true };
  window.AndroidSettings = new Proxy({ getSettingsJson: () => JSON.stringify(s) },
    { get: (t, k) => t[k] || rec('S.' + String(k)) });
  window.AndroidAccounts = new Proxy({ getAccountsJson: () => JSON.stringify({ accounts: [], providers: [], defaults: {}, order: [] }) },
    { get: (t, k) => t[k] || (() => '{}') });
  window.AndroidAppearance = new Proxy({}, { get: () => () => '{}' });
  window.AndroidStorage = new Proxy({}, { get: () => () => {} });
  window.AndroidBackup = new Proxy({}, { get: (t, k) => rec('BK.' + String(k)) });
});
await p.goto(pageUrl('settings.html'));
await p.waitForTimeout(300);
const called = (name) => p.evaluate(n => window.calls.filter(c => c[0] === n), name);
const snackText = () => p.evaluate(() => document.getElementById('snackbar').textContent);
const dialogTitle = () => p.evaluate(() => { const d = [...document.querySelectorAll('.dialog h2')].pop(); return d ? d.textContent : null; });
const r = {};

// Export
await p.click('#exportSetupRow');
r.exportCalled = (await called('BK.exportSetup')).length === 1;
r.savedBeforeExport = (await called('S.saveSettingsAuto')).length >= 1;
await p.evaluate(() => onSetupExported(JSON.stringify({ ok: true, message: 'Setup saved. It has no logins.' })));
r.exportSnack = (await snackText()).includes('Setup saved');

// A bad file: just a message, no prompt
await p.click('#importSetupRow');
r.importCalled = (await called('BK.importSetup')).length === 1;
await p.evaluate(() => onSetupFile(JSON.stringify({ ok: false, message: 'This isn’t an LLM Central setup file.' })));
r.badFileSnack = (await snackText()).includes('isn’t an LLM Central');
r.noDialogForBadFile = (await dialogTitle()) === null;

// A good file: prompt 1
const evil = '<img src=x onerror="window.pwned=1">';
const summary = { ok: true, app: '1.0.0', exported: '2026-11-08T12:00:00Z', accounts: 4, scripts: 1, skipped: 0,
  add: { added: ['Claude · Personal'], alreadyHere: ['Claude · Work'], removed: [], notAdded: 0, scriptsImported: 1, scriptsOff: 1 },
  replace: { added: ['Claude · ' + evil], alreadyHere: [], removed: ['ChatGPT', 'Brave Search'], notAdded: 1, scriptsImported: 1, scriptsOff: 1 } };
await p.click('#importSetupRow');
await p.evaluate(s => onSetupFile(JSON.stringify(s)), summary);
await p.waitForTimeout(250);
r.prompt1 = await dialogTitle();
r.addSelectedFirst = await p.evaluate(() => document.querySelector('.dialog [role=radio][aria-checked=true] .title').textContent);
if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/backup-prompt1.png' });
await p.click('.dialog [role=radio]:nth-child(2)');
await p.click('.dialog .actions button:nth-child(2)'); // Next
await p.waitForTimeout(250);
r.prompt2 = await dialogTitle();
r.prompt2Text = await p.evaluate(() => [...document.querySelectorAll('.dialog li')].map(li => li.textContent));
r.confirmLabel = await p.evaluate(() => document.querySelector('.dialog .actions button:nth-child(2)').textContent);
r.injected = await p.evaluate(() => !!document.querySelector('.dialog img') || window.pwned === 1);
if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/backup-prompt2.png' });
// Back returns to prompt 1 with Replace still chosen, then forward again
await p.click('.dialog .actions button:nth-child(1)');
await p.waitForTimeout(200);
r.backKeepsReplace = await p.evaluate(() => document.querySelector('.dialog [role=radio][aria-checked=true] .title').textContent);
await p.click('.dialog .actions button:nth-child(2)');
await p.waitForTimeout(200);
const savesBefore = (await called('S.saveSettingsAuto')).length;
await p.click('.dialog .actions button:nth-child(2)'); // Replace and remove
r.applied = (await called('BK.applyImport')).map(c => c[1]);
// After confirming, nothing the page still holds may be saved over the import (blur / typing timer / Back).
await p.focus('#ask_duck_suffix'); await p.keyboard.type('x'); await p.evaluate(() => document.activeElement.blur());
await p.waitForTimeout(800);
await p.evaluate(() => window.handleBack());
r.savesAfterConfirm = (await called('S.saveSettingsAuto')).length - savesBefore;
r.overlaysLeft = await p.evaluate(() => document.querySelectorAll('.scrim').length);
await b.close();

console.log(JSON.stringify({ ...r, errors }, null, 1));
const ok = r.exportCalled && r.savedBeforeExport && r.exportSnack && r.importCalled && r.badFileSnack
  && r.noDialogForBadFile && r.prompt1 === 'Import setup?' && r.addSelectedFirst === 'Add to my accounts'
  && r.prompt2 === 'Replace your setup?' && r.prompt2Text.some(t => t.includes('ChatGPT, Brave Search'))
  && r.prompt2Text.some(t => t.includes(evil)) && !r.injected && r.confirmLabel === 'Replace and remove'
  && r.backKeepsReplace === 'Replace my accounts' && r.applied.length === 1 && r.applied[0] === 'replace'
  && r.savesAfterConfirm === 0 && r.overlaysLeft === 0 && errors.length === 0;
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
