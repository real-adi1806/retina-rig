// Drives the live view headless against the simulated feed and checks it against ground truth.
// Run from anywhere:  node run-test.mjs     (writes RESULTS.md and three screenshots here)
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const APP = process.env.APP_NODE_MODULES || 'playwright-core';   // npm install playwright-core, or point APP_NODE_MODULES at an install
const { chromium } = createRequire(import.meta.url)(APP);
const gt = JSON.parse(fs.readFileSync(path.join(HERE, 'ground-truth.json'), 'utf8'));
const { meta, frames: truth } = gt;

// Thresholds (from the brief).
const CENTRE_TOL = 0.05, DISC_TOL = 0.15, SPEARMAN_MIN = 0.8, LOW_DEFOCUS_SIGMA = 1.0, DISC_PASS_FRACTION = 0.95;

const MIME = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.webm': 'video/webm', '.mp4': 'video/mp4', '.json': 'application/json' };
const server = http.createServer((req, res) => {
  const p = path.join(ROOT, decodeURIComponent(req.url.split('?')[0]).replace(/^\/$/, '/index.html'));
  if (!p.startsWith(ROOT) || !fs.existsSync(p)) { res.writeHead(404); res.end(); return; }
  const stat = fs.statSync(p), range = req.headers.range;
  const type = MIME[path.extname(p)] || 'application/octet-stream';
  if (range) {
    const [a, b] = range.replace('bytes=', '').split('-');
    const start = +a, end = b ? +b : stat.size - 1;
    res.writeHead(206, { 'Content-Type': type, 'Accept-Ranges': 'bytes', 'Content-Range': `bytes ${start}-${end}/${stat.size}`, 'Content-Length': end - start + 1 });
    fs.createReadStream(p, { start, end }).pipe(res);
  } else {
    res.writeHead(200, { 'Content-Type': type, 'Accept-Ranges': 'bytes', 'Content-Length': stat.size });
    fs.createReadStream(p).pipe(res);
  }
});
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const url = `http://127.0.0.1:${server.address().port}/index.html`;

function rank(a) {
  const idx = a.map((v, i) => [v, i]).sort((x, y) => x[0] - y[0]);
  const r = new Array(a.length);
  for (let i = 0; i < idx.length;) {
    let j = i; while (j + 1 < idx.length && idx[j + 1][0] === idx[i][0]) j++;
    const avg = (i + j) / 2 + 1; for (let k = i; k <= j; k++) r[idx[k][1]] = avg; i = j + 1;
  }
  return r;
}
function pearson(x, y) {
  const n = x.length, mx = x.reduce((s, v) => s + v, 0) / n, my = y.reduce((s, v) => s + v, 0) / n;
  let sxy = 0, sxx = 0, syy = 0;
  for (let i = 0; i < n; i++) { sxy += (x[i] - mx) * (y[i] - my); sxx += (x[i] - mx) ** 2; syy += (y[i] - my) ** 2; }
  return sxy / Math.sqrt(sxx * syy);
}
const spearman = (x, y) => pearson(rank(x), rank(y));
const pct = (a, q) => { const s = [...a].sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.floor(q * s.length))]; };
const f = (v, d = 3) => (v === null || v === undefined || Number.isNaN(v) ? 'n/a' : v.toFixed(d));

const browser = await chromium.launch({ headless: true });
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
await page.goto(url);
await page.setInputFiles('#fileVideo', path.join(HERE, 'test-feed.webm'));   // the file, not a camera
await page.waitForFunction(() => window.liveview.source.ready && window.liveview.source.video.readyState >= 2, null, { timeout: 20000 });
await page.evaluate(() => { window.liveview.source.video.pause(); window.liveview.resetSession(); });

const FPS = meta.fps;
async function analyseFrame(i) {
  return page.evaluate(async ({ i, FPS }) => {
    const v = window.liveview.source.video;
    v.currentTime = (i + 0.5) / FPS;
    await new Promise((r) => { if (!v.seeking) return r(); v.addEventListener('seeked', r, { once: true }); });
    await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)));
    return window.liveview.analyseNow();
  }, { i, FPS });
}

const out = new Array(truth.length);
for (let i = 0; i < truth.length; i++) out[i] = await analyseFrame(i);

// 1. Field centre
const cErr = [], rErr = [];
truth.forEach((g, i) => {
  const m = out[i]; if (!m || !m.field.found) { cErr.push(Infinity); rErr.push(Infinity); return; }
  cErr.push(Math.hypot(m.field.cx - g.field_upright.cx, m.field.cy - g.field_upright.cy) / g.field_upright.r);
  rErr.push(Math.abs(m.field.r - g.field_upright.r) / g.field_upright.r);
});
const centreMax = Math.max(...cErr), centreMean = cErr.reduce((s, v) => s + v, 0) / cErr.length;

// 2. Optic disc on low-defocus frames
const low = truth.map((g, i) => i).filter((i) => truth[i].defocus_sigma <= LOW_DEFOCUS_SIGMA);
const discErr = (i) => { const m = out[i], g = truth[i]; if (!m || !m.disc.found) return Infinity; return Math.hypot(m.disc.x - g.disc_upright.x, m.disc.y - g.disc_upright.y) / g.field_upright.r; };
const lowErr = low.map(discErr), lowOk = lowErr.filter((e) => e <= DISC_TOL).length;
const lowGlare = low.filter((i) => truth[i].glare), lowClean = low.filter((i) => !truth[i].glare);
const okIn = (arr) => arr.filter((i) => discErr(i) <= DISC_TOL).length;
const allErr = truth.map((g, i) => discErr(i));
const gSeg = truth.map((g, i) => i).filter((i) => truth[i].glare), gErr = gSeg.map(discErr);
const gOk = gErr.filter((e) => e <= DISC_TOL).length;

// 3. Focus rank correlation
const fx = out.map((m) => (m && m.focus.raw !== null ? m.focus.raw : 0)), sh = truth.map((g) => g.sharpness);
const rho = spearman(fx, sh);
const plain = truth.map((g, i) => i).filter((i) => !truth[i].glare && truth[i].gain > 0.99);
const rhoPlain = spearman(plain.map((i) => fx[i]), plain.map((i) => sh[i]));
const sharpest = truth.reduce((b, g, i) => (g.defocus_sigma < truth[b].defocus_sigma ? i : b), 0);
const focusPeak = fx.indexOf(Math.max(...fx));

// 4. Glare warning
let tp = 0, fn = 0, fp = 0, tn = 0, edgeIgnored = 0;
const glareFlags = truth.map((g) => g.glare);
truth.forEach((g, i) => {
  const near = glareFlags[i - 1] !== g.glare || glareFlags[i + 1] !== g.glare;   // transition frames: video seek may land one frame off
  const w = out[i].glare.warn;
  if (near && i > 0 && i < truth.length - 1) { edgeIgnored++; return; }
  if (g.glare) { w ? tp++ : fn++; } else { w ? fp++ : tn++; }
});
const exposureRho = spearman(out.map((m) => m.exposure), truth.map((g) => g.brightness));

// Real-time speed: play the clip and read the app's own counter.
await page.evaluate(() => { const v = window.liveview.source.video; v.currentTime = 0; v.play(); });
await page.waitForTimeout(4500);
const fpsText = await page.textContent('#fpsText');
await page.evaluate(() => window.liveview.source.video.pause());
const perFrameMs = await page.evaluate(() => { const t0 = performance.now(); for (let k = 0; k < 40; k++) window.liveview.analyseNow(); return (performance.now() - t0) / 40; });

// Screenshots
async function shot(i, name, vessels) {
  await page.evaluate((v) => { document.getElementById('optVessels').checked = v; }, !!vessels);
  await analyseFrame(i);
  await page.waitForTimeout(150);
  await page.screenshot({ path: path.join(HERE, name) });
}
const sharpIdx = sharpest;
const blurIdx = truth.map((g, i) => i).filter((i) => truth[i].defocus_sigma > 4 && !truth[i].glare && truth[i].gain > 0.99)
  .reduce((b, i) => (cErr[i] > cErr[b] ? i : b), 0);
const glareIdx = truth.findIndex((g) => g.glare) + 8;
await page.evaluate(() => window.liveview.resetSession());
for (let i = 0; i < truth.length; i += 3) await analyseFrame(i);   // re-establish the session best before the shots
await shot(sharpIdx, 'screenshot-sharp.png', true);
await shot(blurIdx, 'screenshot-blurred-arrow.png', false);
await shot(glareIdx, 'screenshot-glare.png', false);
await browser.close(); server.close();

// Verdicts
const checks = [
  ['Field centre error < 5% of radius (all frames, max)', centreMax < CENTRE_TOL, `max ${f(centreMax * 100, 2)}%, mean ${f(centreMean * 100, 2)}%, 95th pct ${f(pct(cErr, 0.95) * 100, 2)}%; radius error max ${f(Math.max(...rErr) * 100, 2)}%`],
  [`Optic disc within 15% of radius, low-defocus frames (sigma <= ${LOW_DEFOCUS_SIGMA} px, ${low.length} frames)`, lowOk / low.length >= DISC_PASS_FRACTION, `${lowOk}/${low.length} within tolerance (${f((100 * lowOk) / low.length, 1)}%); median error ${f(pct(lowErr, 0.5) * 100, 1)}%, max ${f(Math.max(...lowErr) * 100, 1)}% of radius; glare frames ${okIn(lowGlare)}/${lowGlare.length}, non-glare ${okIn(lowClean)}/${lowClean.length}`],
  ['Focus rank correlation with sharpness > 0.8 (all frames)', rho > SPEARMAN_MIN, `Spearman ${f(rho)} over ${truth.length} frames (${f(rhoPlain)} over ${plain.length} frames with no glare and no dimming); focus peak at frame ${focusPeak}, sharpest frame ${sharpest}`],
  ['Glare warning on in glare segment, off elsewhere', fn === 0 && fp === 0, `glare frames warned ${tp}/${tp + fn}; non-glare frames warned ${fp}/${fp + tn}; ${edgeIgnored} transition frames ignored`],
];
const allPass = checks.every((c) => c[1]) && errors.length === 0;
const lines = [
  '# Live view test results', '',
  `Run: ${new Date().toISOString()}. Feed: test/test-feed.webm (${meta.frames} frames, ${meta.width} by ${meta.height}, ${meta.fps} fps), loaded as a file. Browser: headless Chromium via Playwright. Coordinates compared in upright orientation (Flip 180 on, the default).`, '',
  `Overall: ${allPass ? 'PASS' : 'FAIL'}`, '',
  '| Check | Result | Numbers |', '|---|---|---|',
  ...checks.map((c) => `| ${c[0]} | ${c[1] ? 'PASS' : 'FAIL'} | ${c[2]} |`), '',
  '## Other measurements', '',
  `- Exposure vs ground-truth brightness, Spearman: ${f(exposureRho)}.`,
  `- Disc error over all ${truth.length} frames (including strongly blurred): median ${f(pct(allErr.filter(Number.isFinite), 0.5) * 100, 1)}% of radius; found on ${allErr.filter(Number.isFinite).length} frames.`,
  `- Disc during the glare segment (blur sigma 1.2 to 2.9 px, so outside the gated check): ${gOk}/${gSeg.length} within 15% of radius, median error ${f(pct(gErr, 0.5) * 100, 1)}%, max ${f(Math.max(...gErr) * 100, 1)}%.`,
  `- Speed in headless Chromium on this Mac, playing the clip: ${fpsText} (the display loop runs at the browser frame rate). Analysis plus drawing repeated on one frame: ${f(perFrameMs, 1)} ms per frame. This is not a measurement with a live camera.`,
  `- Page errors: ${errors.length ? errors.join(' | ') : 'none'}.`, '',
  '## Method', '',
  '- ground-truth.json holds, per frame: field centre and radius, disc centre, blur sigma, glare flag, gain and measured brightness.',
  '- The page is driven by seeking the paused video to each frame centre and calling window.liveview.analyseNow().',
  `- Screenshots: screenshot-sharp.png (frame ${sharpIdx}, vessel overlay on), screenshot-blurred-arrow.png (frame ${blurIdx}), screenshot-glare.png (frame ${glareIdx}).`,
  '- Disc check uses sigma <= 1 px as "low defocus". The simulated feed is synthetic: passing here says the code works on this simulation, not that it will on the physical rig.', '',
];
fs.writeFileSync(path.join(HERE, 'RESULTS.md'), lines.join('\n'));
console.log(lines.join('\n'));
process.exit(allPass ? 0 : 1);
