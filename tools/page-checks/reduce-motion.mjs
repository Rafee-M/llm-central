// assets/js/reduce_motion.js (web/ReduceMotion, Appearance → "Reduce animations", 2026-11-06): WebView has no setting
// for the "prefers-reduced-motion" media feature (it follows the phone's animation scale), so the app tells each page at
// document start through matchMedia, which is how sites like Lumo decide to stop their animated background.
// Checks: "(prefers-reduced-motion: reduce)" and the bare "(prefers-reduced-motion)" match, "no-preference" doesn't,
// inside longer queries too; other queries are answered by the browser unchanged; running the script twice is harmless;
// a page that asked before still gets a real MediaQueryList (addEventListener works).
// Also Settings → Appearance: the switch is on when the setting is missing and sends one call per tap.
// Run: node reduce-motion.mjs (or npm run check). Exit code 0 = pass.
import { launch, assetPath, pageUrl } from './common.mjs';
import { readFileSync } from 'fs';

const script = readFileSync(assetPath('js/reduce_motion.js'), 'utf8');
const b = await launch();
const p = await b.newPage({ viewport: { width: 412, height: 915 } });
const errors = []; p.on('pageerror', e => errors.push(String(e)));
await p.addInitScript(script);
await p.addInitScript(script); // a second copy (e.g. a frame re-run) must not stack
// A real navigation (init scripts don't run for setContent); the page itself is a stand-in.
await p.route('https://chat.example/', r => r.fulfill({ contentType: 'text/html', body: '<!doctype html><body>page</body>' }));
await p.goto('https://chat.example/');
const r = await p.evaluate(() => {
  const m = q => window.matchMedia(q).matches;
  const list = window.matchMedia('(prefers-reduced-motion: reduce)');
  let listenerOk = true; try { list.addEventListener('change', () => {}); } catch (e) { listenerOk = false; }
  return {
    reduce: m('(prefers-reduced-motion: reduce)'), spaced: m('( prefers-reduced-motion:reduce )'),
    upper: m('(PREFERS-REDUCED-MOTION: REDUCE)'), bare: m('(prefers-reduced-motion)'),
    noPref: m('(prefers-reduced-motion: no-preference)'), combined: m('screen and (prefers-reduced-motion: reduce)'),
    notReduce: m('not all and (prefers-reduced-motion: reduce)'),
    width: m('(min-width: 400px)'), narrow: m('(max-width: 300px)'), dark: m('(prefers-color-scheme: dark)') === matchMedia('(prefers-color-scheme: dark)').matches,
    isList: list instanceof MediaQueryList, listenerOk
  };
});
// Settings → Appearance row
const s = await b.newPage({ viewport: { width: 412, height: 915 } });
const sErrors = []; s.on('pageerror', e => sErrors.push(String(e)));
await s.addInitScript(() => {
  window.__calls = [];
  const state = { mode: 'system', materialYou: false, materialYouAvailable: false, palette: 'duck', palettes: [] }; // no reduceMotion key
  window.AndroidAppearance = {
    getAppearanceJson: () => JSON.stringify(state),
    setReduceMotion: on => { window.__calls.push(on); state.reduceMotion = on; return JSON.stringify(state); }
  };
  window.AndroidSettings = new Proxy({ getSettingsJson: () => '{}' }, { get: (t, k) => t[k] || (() => {}) });
  window.AndroidAccounts = new Proxy({ getAccountsJson: () => '{"providers":[]}' }, { get: (t, k) => t[k] || (() => '{}') });
  window.AndroidStorage = new Proxy({}, { get: () => () => {} });
});
await s.goto(pageUrl('settings.html'));
await s.waitForTimeout(300);
const before = await s.evaluate(() => { const i = document.getElementById('reduce_motion'); return i && i.checked; });
await s.evaluate(() => document.getElementById('reduce_motion').scrollIntoView());
await s.click('label.switch:has(#reduce_motion)');
await s.waitForTimeout(100);
const after = await s.evaluate(() => ({ checked: document.getElementById('reduce_motion').checked, calls: window.__calls }));
await b.close();
console.log(JSON.stringify({ r, before, after, errors, sErrors }, null, 1));
const ok = r.reduce && r.spaced && r.upper && r.bare && !r.noPref && r.combined && !r.notReduce
  && r.width && !r.narrow && r.dark && r.isList && r.listenerOk && errors.length === 0
  && before === true && after.checked === false && JSON.stringify(after.calls) === '[false]' && sErrors.length === 0;
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
