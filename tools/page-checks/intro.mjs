// First-start intro (assets/intro.html, ui/IntroWindow, owner 2026-11-06; reworked 2026-12-11).
//  Page 1: title "Welcome to LLM Central" in the bundled title font, the subtitle, a "next" button with an arrow.
//  Page 2: every provider in the app's order with its logo and a switch (all on, duck.ai too and NOT locked), a drag
//  handle each; ↑ moves a provider. The last switch that is on can't be switched off (and a note says why).
//  Page 3 "Your main AI": only the kept providers, in page 2's order, as a radio group; duck.ai preselected when kept,
//  else the first kept one; "Open where I left off" on by default. "Get started" sends one answer
//  {enabled, order, main, startOnMain}. Back: 3 → 2 → 1 (handled), 1 → not handled (the app leaves); choices survive.
//  With "reduce motion" the title is shown without animation.
// Run: node intro.mjs (or npm run check). Exit 0 = pass. SHOTS=/dir saves screenshots (light + dark).
import { launch, pageUrl } from './common.mjs';

const PROVIDERS = [['duck', 'duck.ai', 'D', '#DE5833', true], ['chatgpt', 'ChatGPT', 'G', '#10A37F'], ['claude', 'Claude', 'C', '#D97757'],
  ['deepseek', 'DeepSeek', 'DS', '#4D6BFE'], ['zai', 'Z.ai', 'Z', '#3B3B3B'], ['gemini', 'Gemini', 'Ge', '#3186FF'],
  ['venice', 'Venice', 'V', '#E05A2D'], ['lumo', 'Lumo', 'L', '#6D4AFF'], ['brave', 'Brave Search', 'B', '#FF4000', true]]
  .map(([id, name, badge, color, single]) => ({ id, name, badge, color, single: !!single }));
const ALL = PROVIDERS.map(p => p.id);
const b = await launch();
const results = {};
const shot = async (p, name) => { if (process.env.SHOTS) await p.screenshot({ path: process.env.SHOTS + '/' + name + '.png' }); };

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
  const page1 = await p.evaluate(() => ({
    title: document.getElementById('welcomeTitle').innerText.replace(/\s+/g, ' ').trim(),
    lead: document.querySelector('#welcome .lead').textContent,
    font: getComputedStyle(document.getElementById('welcomeTitle')).fontFamily,
    fontLoaded: document.fonts.check('500 44px IntroDisplay'),
    nextLabel: document.getElementById('next').getAttribute('aria-label'),
    others: ['choose', 'main'].every(id => document.getElementById(id).hidden),
    dots: document.querySelectorAll('#welcome .dots span').length,
    wordsVisible: [...document.querySelectorAll('#welcomeTitle .w')].every(w => getComputedStyle(w).opacity === '1')
  }));
  await shot(p, 'intro1-' + scheme);
  await p.click('#next'); await p.waitForTimeout(500);
  const rows = () => p.evaluate(() => [...document.querySelectorAll('#list .prow')].map(r => ({ id: r.dataset.id,
    logo: !!r.querySelector('.badge svg'), on: r.querySelector('input').checked, locked: r.querySelector('input').disabled,
    handle: !!r.querySelector('.drag-handle'), sub: (r.querySelector('.sub') || {}).textContent || '' })));
  const page2 = { visible: await p.evaluate(() => !document.getElementById('choose').hidden), rows: await rows(),
    title: await p.textContent('#chooseTitle') };
  await shot(p, 'intro2-' + scheme);

  // Switch everything off: the last one that is on stays on (locked) and the note says why.
  for (const id of ALL) await p.click(`#list [data-id="${id}"] .switch`, { force: true });
  const allOff = { on: (await rows()).filter(r => r.on).map(r => r.id).join(), locked: (await rows()).filter(r => r.locked).map(r => r.id).join(),
    note: await p.evaluate(() => !document.getElementById('lastOn').hidden),
    described: await p.evaluate(() => document.querySelector('#list [data-id="brave"] input').getAttribute('aria-describedby')) };
  // Back on: duck.ai, Claude, Gemini, Lumo (brave stayed on as the last one: switch it off again, it unlocks)
  for (const id of ['duck', 'claude', 'gemini', 'lumo', 'brave']) await p.click(`#list [data-id="${id}"] .switch`, { force: true });
  const unlocked = { locked: (await rows()).filter(r => r.locked).length, note: await p.evaluate(() => !document.getElementById('lastOn').hidden) };
  // move Lumo up two places
  await p.focus('#list [data-id="lumo"] .drag-handle');
  await p.keyboard.press('ArrowUp'); await p.keyboard.press('ArrowUp');

  await p.click('#toMain'); await p.waitForTimeout(400);
  const page3 = await p.evaluate(() => ({
    visible: !document.getElementById('main').hidden && document.getElementById('choose').hidden,
    title: document.getElementById('mainTitle').textContent,
    group: document.getElementById('mainList').getAttribute('role'),
    options: [...document.querySelectorAll('#mainList [role="radio"]')].map(r => r.dataset.id + (r.getAttribute('aria-checked') === 'true' ? '*' : '')).join(),
    resume: document.getElementById('resume').checked
  }));
  await shot(p, 'intro3-' + scheme);
  // duck.ai switched off afterwards → page 3 is rebuilt without it, preselecting the first kept one (Claude)
  await p.click('#back2'); await p.click('#list [data-id="duck"] .switch', { force: true }); await p.click('#toMain');
  const noDuck = await p.evaluate(() => [...document.querySelectorAll('#mainList [role="radio"]')].map(r => r.dataset.id + (r.getAttribute('aria-checked') === 'true' ? '*' : '')).join());
  // pick Gemini, switch "Open where I left off" off
  await p.click('#mainList [data-id="gemini"]');
  await p.click('#resumeRow .switch', { force: true });
  const back = [];
  back.push(await p.evaluate(() => window.handleBack())); // 3 → 2
  back.push(await p.evaluate(() => !document.getElementById('choose').hidden));
  back.push(await p.evaluate(() => window.handleBack())); // 2 → 1
  back.push(await p.evaluate(() => window.handleBack())); // 1 → leave
  await p.click('#next'); await p.click('#toMain'); await p.waitForTimeout(300);
  const kept = await p.evaluate(() => [...document.querySelectorAll('#mainList [role="radio"]')].map(r => r.dataset.id + (r.getAttribute('aria-checked') === 'true' ? '*' : '')).join());
  await p.click('#start'); await p.click('#start').catch(() => {});
  const calls = await p.evaluate(() => window.__calls);
  results[scheme] = { page1, page2, allOff, unlocked, page3, noDuck, back, kept, calls, errors };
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
  && /IntroDisplay/.test(x.page1.font) && x.page1.fontLoaded && x.page1.others && x.page1.dots === 3 && x.page1.wordsVisible
  && /Next/.test(x.page1.nextLabel)
  && x.page2.visible && x.page2.title === 'Choose your providers'
  && x.page2.rows.map(r => r.id).join() === ALL.join() && x.page2.rows.every(r => r.logo && r.on && r.handle && !r.locked)
  && !x.page2.rows[0].sub.includes('Always')
  && x.allOff.on === 'brave' && x.allOff.locked === 'brave' && x.allOff.note && x.allOff.described === 'lastOn'
  && x.unlocked.locked === 0 && !x.unlocked.note
  && x.page3.visible && x.page3.title === 'Your main AI' && x.page3.group === 'radiogroup'
  && x.page3.options === 'duck*,claude,lumo,gemini' && x.page3.resume === true
  && x.noDuck === 'claude*,lumo,gemini'
  && JSON.stringify(x.back) === '[true,true,true,false]'
  && x.kept === 'claude,lumo,gemini*'
  && x.calls.length === 1
  && JSON.stringify(x.calls[0].order) === JSON.stringify(order)
  && JSON.stringify([...x.calls[0].enabled].sort()) === JSON.stringify(['claude', 'gemini', 'lumo'])
  && x.calls[0].main === 'gemini' && x.calls[0].startOnMain === true);
console.log(ok ? 'PASS' : 'FAIL'); process.exit(ok ? 0 : 1);
