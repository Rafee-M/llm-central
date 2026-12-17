// First-start intro layout (assets/intro.html, 2026-12-11). The owner's phone showed a scrollbar and a "Get started"
// row that wasn't drawn right. The intro opens in a dialog that is first small and then stretched to the full screen
// (ui/IntroWindow: setLayout after show), so this check opens the page at 412×300, then resizes it to the real size,
// and on every page checks: (a) the document itself never scrolls (no WebView scrollbar), (b) the button row ends
// exactly at the screen's bottom edge (the old layout left it floating 35 px above it on a 412×915 screen), (c) on pages 2 and 3 only the list scrolls (on a short screen).
// Run: node intro-layout.mjs. Exit 0 = pass. SHOTS=/dir saves screenshots.
// Old layout measured 2026-12-11: page 2 scrolled the whole document by 261 px at 360×640 and 50 px at 393×851.
import { launch, pageUrl } from './common.mjs';

const PROVIDERS = ['duck', 'chatgpt', 'claude', 'deepseek', 'zai', 'gemini', 'venice', 'lumo', 'brave']
  .map(id => ({ id, name: id, badge: id[0].toUpperCase(), color: '#555555', single: false }));
const b = await launch();
const failures = [];
for (const [w, h] of [[360, 640], [412, 915]]) {
  const p = await b.newPage({ viewport: { width: 412, height: 300 } });
  const errors = []; p.on('pageerror', e => errors.push(String(e)));
  await p.addInitScript(providers => {
    window.AndroidIntro = { info: () => JSON.stringify({ name: 'LLM Central', icon: '', providers }), finish: () => {} };
  }, PROVIDERS);
  await p.goto(pageUrl('intro.html'));
  await p.waitForTimeout(200);
  await p.setViewportSize({ width: w, height: h }); // the dialog is stretched after the page started
  await p.waitForTimeout(1600);
  const measure = (page) => p.evaluate((page) => {
    const sec = document.getElementById(page);
    const bar = sec.querySelector('.bottom').getBoundingClientRect();
    const list = sec.querySelector('.scroll');
    return { docScroll: document.scrollingElement.scrollHeight - innerHeight,
      barTop: bar.top, barBottom: bar.bottom, h: innerHeight,
      listScrolls: list ? list.scrollHeight > list.clientHeight : null };
  }, page);
  const pages = {};
  pages.welcome = await measure('welcome');
  if (process.env.SHOTS) await p.screenshot({ path: `${process.env.SHOTS}/layout1-${w}.png` });
  await p.click('#next'); await p.waitForTimeout(500);
  pages.choose = await measure('choose');
  if (process.env.SHOTS) await p.screenshot({ path: `${process.env.SHOTS}/layout2-${w}.png` });
  await p.click('#toMain'); await p.waitForTimeout(500);
  pages.main = await measure('main');
  if (process.env.SHOTS) await p.screenshot({ path: `${process.env.SHOTS}/layout3-${w}.png` });
  for (const [name, m] of Object.entries(pages)) {
    if (m.docScroll > 0) failures.push(`${w}x${h} ${name}: the document scrolls by ${m.docScroll}px`);
    if (Math.abs(m.barBottom - m.h) > 0.5 || m.barTop < m.h - 120) failures.push(`${w}x${h} ${name}: button row at ${m.barTop}–${m.barBottom} of ${m.h}`);
  }
  if (w === 360 && !pages.choose.listScrolls) failures.push('360x640: the provider list should be the scroller');
  if (errors.length) failures.push(...errors);
  console.log(w, h, JSON.stringify(pages));
  await p.close();
}
await b.close();
console.log(failures.length ? 'FAIL\n' + failures.join('\n') : 'PASS');
process.exit(failures.length ? 1 : 0);
