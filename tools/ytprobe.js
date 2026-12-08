// Loads YouTube's mobile watch page like the car screen does (Android, 1024x~464 CSS px), saves the page's layout
// and screenshots before and after the app's watch layout (android/app/src/main/assets/yt-watch.js).
const { chromium } = require('playwright');
const fs = require('fs');
const dump = () => {
  const out = [];
  const w = (e, d) => {
    if (d > 11) return;
    const r = e.getBoundingClientRect();
    if (r.width > 60 && r.height > 16) out.push(' '.repeat(d) + e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') +
      (typeof e.className == 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 4).join('.') : '') +
      ` [${Math.round(r.left)},${Math.round(r.top)} ${Math.round(r.width)}x${Math.round(r.height)}] ${getComputedStyle(e).position}`);
    for (const c of e.children) w(c, d + 1);
  };
  w(document.body, 0);
  return `W=${innerWidth} H=${innerHeight} url=${location.href} cls=${document.documentElement.className}\n` + out.join('\n');
};
(async () => {
  const b = await chromium.launch();
  for (const [name, w, h, lang] of [['ar', 1024, 464, 'ar-IQ'], ['en', 1024, 464, 'en-US']]) {
    const ctx = await b.newContext({
      viewport: { width: w, height: h }, deviceScaleFactor: 1, isMobile: true, hasTouch: true, locale: lang,
      userAgent: 'Mozilla/5.0 (Linux; Android 11; Car) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36',
    });
    const p = await ctx.newPage();
    await p.goto('https://m.youtube.com/watch?v=aqz-KE-bpKQ', { waitUntil: 'domcontentloaded', timeout: 60000 });
    await p.waitForTimeout(9000);
    fs.writeFileSync(`out/${name}-before.txt`, await p.evaluate(dump));
    await p.screenshot({ path: `out/${name}-before.png` });
    await p.evaluate(fs.readFileSync('android/app/src/main/assets/yt-watch.js', 'utf8'));
    await p.waitForTimeout(2500);
    fs.writeFileSync(`out/${name}-after.txt`, await p.evaluate(dump));
    await p.screenshot({ path: `out/${name}-after.png` });
    await ctx.close();
  }
  await b.close();
})().catch(e => { fs.writeFileSync('out/error.txt', String(e.stack || e)); });
