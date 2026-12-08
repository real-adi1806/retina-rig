/* Per-frame analysis on a downscaled RGBA frame. Namespace: window.LV.createAnalyser */
(function (g) {
  'use strict';
  const LV = (g.LV = g.LV || {});
  const ip = LV.ip;

  const C = {
    fieldThrFactor: 0.5,     // field threshold = this x Otsu level (the rim is darker than the centre)
    minFieldFraction: 0.02,  // field must cover this share of the frame
    innerRadius: 0.9,        // "slightly eroded" field: inside 0.9 of the radius
    satLevel: 245 / 255,     // green at or above this counts as saturated
    satGrowMin: 3,           // pixels around a saturated pixel excluded from focus and disc
    satGrowRadius: 0.2,      // or this share of the field radius, whichever is larger (covers the glare halo)
    glareWarn: 0.004,        // fraction of field pixels saturated
    glareZero: 0.01,         // fraction at which the glare score reaches 0
    exposureLow: 0.2, exposureHigh: 0.7,
    exposureOkLow: 0.25, exposureOkHigh: 0.65,
    centreOk: 0.12, centreZero: 0.62, // in field radii
    focusReady: 0.8,         // relative to the session best
    sweepRatio: 1.4,         // best / lowest must exceed this before focus is trusted
    discSigma: 0.07,         // blur sigma in field radii
    discMinContrast: 0.2,    // peak over field median, relative
    discDrawRadius: 0.14,
    vesselRatio: 0.88,       // green below this share of its local background
    emaAlpha: 0.4,
  };

  g.LV.createAnalyser = function () {
    let w = 0, h = 0, B = null;
    const sess = { best: 0, min: Infinity, ema: null, valid: 0 };

    function alloc(nw, nh) {
      w = nw; h = nh;
      const n = w * h;
      B = {
        L: new Float32Array(n), G: new Float32Array(n), M: new Float32Array(n),
        sat: new Float32Array(n), mask: new Uint8Array(n), vess: new Uint8Array(n),
        labels: new Int32Array(n), stack: new Int32Array(n),
        bl: { a: new Float32Array(n), b: new Float32Array(n), t: new Float32Array(n) },
        hist: new Uint32Array(256), hist2: new Uint32Array(256),
      };
    }

    function reset() { sess.best = 0; sess.min = Infinity; sess.ema = null; sess.valid = 0; }

    function analyse(img, opts) {
      opts = opts || {};
      if (img.width !== w || img.height !== h || !B) alloc(img.width, img.height);
      const n = w * h, d = img.data, L = B.L, G = B.G, hist = B.hist;
      hist.fill(0);
      for (let i = 0, p = 0; i < n; i++, p += 4) {
        const r = d[p], gg = d[p + 1], b = d[p + 2];
        const l = (0.299 * r + 0.587 * gg + 0.114 * b) / 255;
        L[i] = l; G[i] = gg / 255;
        hist[(l * 255) | 0]++;
      }
      const res = { field: { found: false }, focus: { raw: null, smooth: null, best: sess.best, rel: null },
        exposure: { mean: null }, glare: { fraction: null, warn: false }, disc: { found: false },
        quality: 0, ready: false, warnings: [], w, h };

      const otsu = ip.otsu(hist, n) / 255;
      const thr = Math.max(0.03, otsu * C.fieldThrFactor);
      const mask = B.mask;
      for (let i = 0; i < n; i++) mask[i] = L[i] > thr ? 1 : 0;
      const comp = ip.largestComponent(mask, w, h, B.labels, B.stack);
      if (!comp || comp.area < C.minFieldFraction * n) {
        res.warnings.push('No bright circular field found. Check the lens distance and the light.');
        return res;
      }
      const r = Math.sqrt(comp.area / Math.PI);
      const cx = comp.cx, cy = comp.cy;
      const bboxR = ((comp.maxx - comp.minx + 1) + (comp.maxy - comp.miny + 1)) / 4;
      const clipped = comp.minx <= 1 || comp.maxx >= w - 2 || comp.miny <= 1 || comp.maxy >= h - 2;
      const circular = r / bboxR > 0.85;
      res.field = { found: true, cx, cy, r, clipped, circular, otsu, threshold: thr };
      if (clipped) res.warnings.push('The field touches the edge of the frame. Move the camera back or re-centre.');

      // Inner (eroded) field: statistics, glare, saturation neighbourhood.
      const ri = C.innerRadius * r, ri2 = ri * ri;
      const y0 = Math.max(1, Math.floor(cy - ri)), y1 = Math.min(h - 2, Math.ceil(cy + ri));
      const x0 = Math.max(1, Math.floor(cx - ri)), x1 = Math.min(w - 2, Math.ceil(cx + ri));
      const hist2 = B.hist2; hist2.fill(0);
      let cnt = 0, sumL = 0, satCnt = 0;
      const sat = B.sat; sat.fill(0);
      for (let y = y0; y <= y1; y++) {
        const dy = y - cy;
        for (let x = x0; x <= x1; x++) {
          const dx = x - cx;
          if (dx * dx + dy * dy > ri2) continue;
          const i = y * w + x;
          cnt++; sumL += L[i]; hist2[(L[i] * 255) | 0]++;
          if (G[i] >= C.satLevel) { sat[i] = 1; satCnt++; }
        }
      }
      if (cnt < 100) { res.warnings.push('Field too small to analyse.'); return res; }
      const meanL = sumL / cnt;
      let acc = 0, medBin = 0;
      for (let i = 0; i < 256; i++) { acc += hist2[i]; if (acc >= cnt / 2) { medBin = i; break; } }
      const median = medBin / 255;
      const glareFrac = satCnt / cnt;
      res.exposure = { mean: meanL, median };
      res.glare = { fraction: glareFrac, warn: glareFrac > C.glareWarn };

      // Saturation neighbourhood (excluded from focus and disc search).
      let near = null;
      if (satCnt > 0) near = ip.boxBlur(sat, w, h, Math.max(C.satGrowMin, Math.round(C.satGrowRadius * r)), 1, B.bl);
      // `near` lives in B.bl.a; copy it because later blurs reuse that buffer.
      let nearMask = null;
      if (near) { nearMask = B.vess; for (let i = 0; i < n; i++) nearMask[i] = near[i] > 1e-4 ? 1 : 0; }

      // Focus: variance of the Laplacian of the green channel, divided by mean green squared.
      let s1 = 0, s2 = 0, fc = 0, sg = 0;
      for (let y = y0; y <= y1; y++) {
        const dy = y - cy;
        for (let x = x0; x <= x1; x++) {
          const dx = x - cx;
          if (dx * dx + dy * dy > ri2) continue;
          const i = y * w + x;
          if (nearMask && nearMask[i]) continue;
          const lap = 4 * G[i] - G[i - 1] - G[i + 1] - G[i - w] - G[i + w];
          s1 += lap; s2 += lap * lap; sg += G[i]; fc++;
        }
      }
      if (fc > 100) {
        const m = s1 / fc, v = s2 / fc - m * m, mg = sg / fc;
        const raw = (v / (mg * mg + 1e-6)) * 1000;
        sess.ema = sess.ema === null ? raw : sess.ema + C.emaAlpha * (raw - sess.ema);
        if (!opts.freezeSession) {
          sess.valid++;
          if (raw > sess.best) sess.best = raw;
          if (sess.ema < sess.min) sess.min = sess.ema;
        }
        res.focus = { raw, smooth: sess.ema, best: sess.best, rel: sess.best > 0 ? raw / sess.best : null,
          sweepSeen: sess.best > sess.min * C.sweepRatio };
      }

      // Optic disc estimate: brightest blob of a heavily blurred brightness map.
      const M = B.M;
      M.fill(median);
      for (let y = y0; y <= y1; y++) {
        const dy = y - cy;
        for (let x = x0; x <= x1; x++) {
          const dx = x - cx;
          if (dx * dx + dy * dy > ri2) continue;
          const i = y * w + x;
          if (!(nearMask && nearMask[i])) M[i] = L[i];
        }
      }
      const kD = ip.kForSigma(Math.max(1.5, C.discSigma * r), 3);
      const blurred = ip.boxBlur(M, w, h, kD, 3, B.bl);
      let peak = -1, px = 0, py = 0;
      const rs2 = (0.8 * r) * (0.8 * r);
      for (let y = y0; y <= y1; y++) {
        const dy = y - cy;
        for (let x = x0; x <= x1; x++) {
          const dx = x - cx;
          if (dx * dx + dy * dy > rs2) continue;
          const v = blurred[y * w + x];
          if (v > peak) { peak = v; px = x; py = y; }
        }
      }
      const contrast = (peak - median) / Math.max(median, 0.02);
      res.disc = { found: contrast >= C.discMinContrast, x: px, y: py, contrast };

      // Vessel-like structures: dark thin lines relative to a local background.
      if (opts.vessels) {
        const bg = ip.boxBlur(G, w, h, ip.kForSigma(0.06 * r, 2), 2, B.bl);
        const vs = B.vess, rv2 = (0.95 * r) * (0.95 * r);
        vs.fill(0);
        for (let y = y0; y <= y1; y++) {
          const dy = y - cy;
          for (let x = x0; x <= x1; x++) {
            const dx = x - cx;
            if (dx * dx + dy * dy > rv2) continue;
            const i = y * w + x;
            if (G[i] < bg[i] * C.vesselRatio && bg[i] > 0.05 && !G_isSat(i)) vs[i] = 1;
          }
        }
        // Drop isolated specks: keep a pixel only if it has two marked neighbours.
        const keep = new Uint8Array(vs);
        for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) {
          const i = y * w + x;
          if (!vs[i]) continue;
          const nb = vs[i - 1] + vs[i + 1] + vs[i - w] + vs[i + w] + vs[i - w - 1] + vs[i - w + 1] + vs[i + w - 1] + vs[i + w + 1];
          if (nb < 2) keep[i] = 0;
        }
        res.vessels = keep;
      }
      function G_isSat(i) { return G[i] >= C.satLevel; }

      // Guidance, scores and readiness.
      const dxn = (cx - (w - 1) / 2) / r, dyn = (cy - (h - 1) / 2) / r;
      const dist = Math.hypot(dxn, dyn);
      res.field.offset = { dx: dxn, dy: dyn, dist };
      const centreOk = dist <= C.centreOk;
      const centreScore = ip.clamp01(1 - Math.max(0, dist - C.centreOk) / (C.centreZero - C.centreOk));
      const glareScore = ip.clamp01(1 - glareFrac / C.glareZero);
      let expoScore = 1;
      if (meanL < C.exposureOkLow) expoScore = ip.clamp01((meanL - 0.08) / (C.exposureOkLow - 0.08));
      else if (meanL > C.exposureOkHigh) expoScore = ip.clamp01((0.9 - meanL) / (0.9 - C.exposureOkHigh));
      const expoOk = meanL >= C.exposureOkLow && meanL <= C.exposureOkHigh;
      const focusRel = res.focus.rel === null ? 0 : res.focus.rel;
      const focusScore = ip.clamp01(focusRel);
      res.quality = Math.round(100 * (0.4 * focusScore + 0.2 * centreScore + 0.2 * glareScore + 0.2 * expoScore));
      res.scores = { focus: focusScore, centre: centreScore, glare: glareScore, exposure: expoScore };

      if (!centreOk) res.warnings.push('Field is off centre.');
      if (res.glare.warn) res.warnings.push('Glare: bright reflections cover ' + (glareFrac * 100).toFixed(1) + '% of the field. Tilt the rig slightly.');
      if (meanL < C.exposureLow) res.warnings.push('Image is dim.');
      else if (meanL > C.exposureHigh) res.warnings.push('Image is too bright.');
      if (!circular && !clipped) res.warnings.push('The bright area is not circular.');
      const focusOk = res.focus.rel !== null && focusRel >= C.focusReady && res.focus.sweepSeen && sess.valid >= 15;
      if (!focusOk) res.warnings.push(res.focus.sweepSeen ? 'Out of focus. Adjust until the focus bar reaches the best mark.' : 'Focus not yet calibrated: move through focus once.');
      res.checks = { focus: focusOk, centre: centreOk, glare: !res.glare.warn, exposure: expoOk, field: !clipped && circular };
      res.ready = focusOk && centreOk && !res.glare.warn && expoOk && !clipped && circular;
      return res;
    }
    return { analyse, reset, session: sess, config: C };
  };
})(window);
