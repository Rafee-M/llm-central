// First-start intro (assets/intro.html, ui/IntroWindow, owner 2026-11-06).
//  Page 1: title "Welcome to LLM Central" in the bundled title font, the subtitle, a "next" button with an arrow.
//  Page 2: every provider in the app's order with its logo and a switch (all on; duck.ai on and locked), a drag
//  handle each; ↑ moves a provider; switching some off and "Get started" sends one answer with exactly the providers
//  left on (duck.ai always) and the new order. Back: page 2 → page 1 (handled), page 1 → not handled (the app leaves);
//  the choices survive going back and forth. With "reduce motion" the title is shown without animation.
// Run: node intro.mjs (or npm run check). Exit 0 = pass. SHOTS=/dir saves page1/page2 screenshots (light + dark).
import { launch, pageUrl } from './common.mjs';

const PROVIDERS = [['duck', 'duck.ai', 'D', '#DE5833', true], ['chatgpt', 'ChatGPT', 'G', '#10A37F'], ['claude', 'Claude', 'C', '#D97757'],
  ['deepseek', 'DeepSeek', 'DS', '#4D6BFE'], ['zai', 'Z.ai', 'Z', '#3B3B3B'], ['gemini', 'Gemini', 'Ge', '#3186FF'],
  ['venice', 'Venice', 'V', '#E05A2D'], ['lumo', 'Lumo', 'L', '#6D4AFF'], ['brave', 'Brave Search', 'B', '#FF4000', true]]
  .map(([id, name, badge, color, single]) => ({ id, name, badge, color, single: !!single }));
const b = await launch();
const results = {};
for (const scheme of ['light', 'dark']) {
  const p = await b.newPage({ viewport: { width: 412, height: 915 }, colorScheme: scheme });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(providers => {
    window.__calls = [];
    window.AndroidIntro = { info: () => JSON.stringify({ name: 'LLM Central', icon: '', providers }),
      finish: json => window.__calls.push(JSON.parse(json)) };
  }, PROVIDERS);
  await p.goto(pageUrl('intro.html'));
  await p.waitForTimeout(1800); // the reveal is over
  const page1 = await p.evaluate(async () => ({
    title: document.getElementById('welcomeTitle').innerText.replace(/\s+/g, ' ').trim(),
    lead: document.querySelector('#welcome .lead').textContent,
    font: getComputedStyle(document.getElementById('welcomeTitle')).fontFamily,
    fontLoaded: document.fonts.check('500 44px IntroDisplay'),
    nextLabel: document.getElementById('next').getAttribute('aria-label'),
    page2Hidden: document.getElementById('choose').hidden,
    wordsVisible: [...document.querySelectorAll('#welcomeTitle .w')].every(w => getComputedStyle(w).opacity === '1')
  }));
  if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/intro1-' + scheme + '.png' });
  await p.click('#next'); await p.waitForTimeout(500);
  const rows = () => p.evaluate(() => [...document.querySelectorAll('#list .prow')].map(r => ({ id: r.dataset.id,
    logo: !!r.querySelector('.badge svg'), on: r.querySelector('input').checked, locked: r.querySelector('input').disabled,
    handle: !!r.querySelector('.drag-handle'), sub: (r.querySelector('.sub') || {}).textContent || '' })));
  const page2 = { visible: await p.evaluate(() => !document.getElementById('choose').hidden && document.getElementById('welcome').hidden),
    rows: await rows() };
  if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/intro2-' + scheme + '.png', fullPage: true });
  // switch off ChatGPT and DeepSeek (by clicking the switch), try duck.ai's (locked), move Lumo up two places
  for (const id of ['chatgpt', 'deepseek', 'duck']) await p.click(`#list [data-id="${id}"] .switch`, { force: true });
  await p.focus('#list [data-id="lumo"] .drag-handle');
  await p.keyboard.press('ArrowUp'); await p.keyboard.press('ArrowUp');
  const back1 = await p.evaluate(() => window.handleBack());
  const onPage1 = await p.evaluate(() => !document.getElementById('welcome').hidden);
  const back2 = await p.evaluate(() => window.handleBack());
  await p.click('#next'); await p.waitForTimeout(400);
  const kept = await rows();
  await p.click('#start'); await p.click('#start').catch(() => {});
  const calls = await p.evaluate(() => window.__calls);
  results[scheme] = { page1, page2, back1, onPage1, back2, kept: kept.map(r => r.id + (r.on ? '' : ':off')).join(','), calls, errors };
  await p.close();
}
// reduced motion: nothing animates
const r = await b.newPage({ viewport: { width: 412, height: 915 }, reducedMotion: 'reduce' });
await r.goto(pageUrl('intro.html'));
const still = await r.evaluate(() => [...document.querySelectorAll('#welcomeTitle .w')].every(w => getComputedStyle(w).animationName === 'none'));
await b.close();
console.log(JSON.stringify({ results, still }, null, 1));
const order = ['duck', 'chatgpt', 'claude', 'deepseek', 'zai', 'lumo', 'gemini', 'venice', 'brave'];
const ok = still && Object.values(results).every(x =>
  x.errors.length === 0 && x.page1.title === 'Welcome to LLM Central'
  && x.page1.lead === 'You can use multiple providers with as many accounts as you desire'
  && /IntroDisplay/.test(x.page1.font) && x.page1.fontLoaded && x.page1.page2Hidden && x.page1.wordsVisible && /Next/.test(x.page1.nextLabel)
  && x.page2.visible && x.page2.rows.map(r => r.id).join(',') === PROVIDERS.map(p => p.id).join(',')
  && x.page2.rows.every(r => r.logo && r.on && r.handle) && x.page2.rows.filter(r => r.locked).map(r => r.id).join() === 'duck'
  && x.back1 === true && x.onPage1 && x.back2 === false
  && x.kept === order.map(id => id + (id === 'chatgpt' || id === 'deepseek' ? ':off' : '')).join(',')
  && x.calls.length === 1
  && JSON.stringify(x.calls[0].order) === JSON.stringify(order)
  && JSON.stringify([...x.calls[0].enabled].sort()) === JSON.stringify(['brave', 'claude', 'duck', 'gemini', 'lumo', 'venice', 'zai']));
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
