/* Small image-processing helpers. No dependencies. Namespace: window.LV.ip */
(function (g) {
  'use strict';
  const LV = (g.LV = g.LV || {});
  const ip = (LV.ip = {});

  /** Otsu threshold on a 256-bin histogram; returns a bin index 0..255. */
  ip.otsu = function (hist, total) {
    let sumAll = 0;
    for (let i = 0; i < 256; i++) sumAll += i * hist[i];
    let wB = 0, sumB = 0, best = -1, thr = 0;
    for (let t = 0; t < 256; t++) {
      wB += hist[t];
      if (wB === 0) continue;
      const wF = total - wB;
      if (wF === 0) break;
      sumB += t * hist[t];
      const mB = sumB / wB, mF = (sumAll - sumB) / wF;
      const between = wB * wF * (mB - mF) * (mB - mF);
      if (between > best) { best = between; thr = t; }
    }
    return thr;
  };

  /** One separable box blur pass (edge replicated). Writes dst; tmp is scratch. */
  function blurOnce(src, dst, tmp, w, h, k) {
    const inv = 1 / (2 * k + 1);
    for (let y = 0; y < h; y++) {
      const row = y * w;
      let sum = 0;
      for (let i = -k; i <= k; i++) sum += src[row + (i < 0 ? 0 : i >= w ? w - 1 : i)];
      for (let x = 0; x < w; x++) {
        tmp[row + x] = sum * inv;
        const a = x + k + 1, b = x - k;
        sum += src[row + (a >= w ? w - 1 : a)] - src[row + (b < 0 ? 0 : b)];
      }
    }
    for (let x = 0; x < w; x++) {
      let sum = 0;
      for (let i = -k; i <= k; i++) sum += tmp[(i < 0 ? 0 : i >= h ? h - 1 : i) * w + x];
      for (let y = 0; y < h; y++) {
        dst[y * w + x] = sum * inv;
        const a = y + k + 1, b = y - k;
        sum += tmp[(a >= h ? h - 1 : a) * w + x] - tmp[(b < 0 ? 0 : b) * w + x];
      }
    }
  }

  /**
   * Repeated box blur (3 passes approximates a Gaussian). Never writes into src.
   * bufs = {a, b, t} Float32Arrays of w*h. Returns bufs.a or bufs.b, valid until the next call.
   */
  ip.boxBlur = function (src, w, h, k, passes, bufs) {
    let cur = src;
    for (let p = 0; p < passes; p++) {
      const out = p % 2 === 0 ? bufs.a : bufs.b;
      blurOnce(cur, out, bufs.t, w, h, k);
      cur = out;
    }
    return cur;
  };

  /** Box half-width k such that `passes` box passes have standard deviation about sigma. */
  ip.kForSigma = function (sigma, passes) {
    const width = Math.sqrt(1 + (12 * sigma * sigma) / passes);
    return Math.max(1, Math.round((width - 1) / 2));
  };

  /**
   * Largest 4-connected component of mask. Holes are filled row by row (span fill).
   * labels (Int32Array) and stack (Int32Array) are scratch of size w*h.
   * Returns {area, cx, cy, minx, maxx, miny, maxy} or null.
   */
  ip.largestComponent = function (mask, w, h, labels, stack) {
    labels.fill(0);
    let bestId = 0, bestArea = 0, id = 0;
    for (let s = 0; s < w * h; s++) {
      if (!mask[s] || labels[s]) continue;
      id++;
      let sp = 0, area = 0;
      stack[sp++] = s; labels[s] = id;
      while (sp) {
        const p = stack[--sp]; area++;
        const x = p % w;
        if (x > 0 && mask[p - 1] && !labels[p - 1]) { labels[p - 1] = id; stack[sp++] = p - 1; }
        if (x < w - 1 && mask[p + 1] && !labels[p + 1]) { labels[p + 1] = id; stack[sp++] = p + 1; }
        if (p >= w && mask[p - w] && !labels[p - w]) { labels[p - w] = id; stack[sp++] = p - w; }
        if (p < w * (h - 1) && mask[p + w] && !labels[p + w]) { labels[p + w] = id; stack[sp++] = p + w; }
      }
      if (area > bestArea) { bestArea = area; bestId = id; }
    }
    if (!bestId) return null;
    let area = 0, sx = 0, sy = 0, minx = w, maxx = -1, miny = h, maxy = -1;
    for (let y = 0; y < h; y++) {
      let lo = -1, hi = -1;
      const row = y * w;
      for (let x = 0; x < w; x++) if (labels[row + x] === bestId) { if (lo < 0) lo = x; hi = x; }
      if (lo < 0) continue;
      const len = hi - lo + 1;
      area += len; sx += ((lo + hi) / 2) * len; sy += y * len;
      if (lo < minx) minx = lo;
      if (hi > maxx) maxx = hi;
      if (y < miny) miny = y;
      maxy = y;
    }
    return { area, cx: sx / area, cy: sy / area, minx, maxx, miny, maxy };
  };

  ip.clamp01 = (v) => (v < 0 ? 0 : v > 1 ? 1 : v);
})(window);
