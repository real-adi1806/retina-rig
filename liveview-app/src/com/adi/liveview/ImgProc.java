package com.adi.liveview;

/** Small image helpers, ported from liveview/js/imgproc.js. Plain Java, no Android imports. */
final class ImgProc {
    private ImgProc() {}

    /** Otsu threshold on a 256-bin histogram; returns a bin index 0..255. */
    static int otsu(int[] hist, int total) {
        double sumAll = 0;
        for (int i = 0; i < 256; i++) sumAll += (double) i * hist[i];
        double wB = 0, sumB = 0, bestVal = -1;
        int thr = 0;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            double wF = total - wB;
            if (wF == 0) break;
            sumB += (double) t * hist[t];
            double mB = sumB / wB, mF = (sumAll - sumB) / wF;
            double between = wB * wF * (mB - mF) * (mB - mF);
            if (between > bestVal) { bestVal = between; thr = t; }
        }
        return thr;
    }

    /** One separable box blur pass with edges replicated. Writes dst; tmp is scratch. */
    private static void blurOnce(float[] src, float[] dst, float[] tmp, int w, int h, int k) {
        float inv = 1f / (2 * k + 1);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            float sum = 0;
            for (int i = -k; i <= k; i++) sum += src[row + (i < 0 ? 0 : i >= w ? w - 1 : i)];
            for (int x = 0; x < w; x++) {
                tmp[row + x] = sum * inv;
                int a = x + k + 1, b = x - k;
                sum += src[row + (a >= w ? w - 1 : a)] - src[row + (b < 0 ? 0 : b)];
            }
        }
        for (int x = 0; x < w; x++) {
            float sum = 0;
            for (int i = -k; i <= k; i++) sum += tmp[(i < 0 ? 0 : i >= h ? h - 1 : i) * w + x];
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = sum * inv;
                int a = y + k + 1, b = y - k;
                sum += tmp[(a >= h ? h - 1 : a) * w + x] - tmp[(b < 0 ? 0 : b) * w + x];
            }
        }
    }

    /**
     * Repeated box blur (3 passes approximates a Gaussian). Never writes into src.
     * Returns a or b, valid until the next call that uses the same buffers.
     */
    static float[] boxBlur(float[] src, int w, int h, int k, int passes, float[] a, float[] b, float[] t) {
        float[] cur = src;
        for (int p = 0; p < passes; p++) {
            float[] out = p % 2 == 0 ? a : b;
            blurOnce(cur, out, t, w, h, k);
            cur = out;
        }
        return cur;
    }

    /** Box half-width k such that `passes` box passes have a standard deviation of about sigma. */
    static int kForSigma(float sigma, int passes) {
        double width = Math.sqrt(1 + (12.0 * sigma * sigma) / passes);
        return Math.max(1, (int) Math.round((width - 1) / 2));
    }

    static final class Component {
        int area, minx, maxx, miny, maxy;
        float cx, cy;
    }

    /**
     * Largest 4-connected component of mask. Holes are filled row by row (span fill).
     * labels and stack are scratch of size w*h. Returns null when the mask is empty.
     */
    static Component largestComponent(byte[] mask, int w, int h, int[] labels, int[] stack) {
        java.util.Arrays.fill(labels, 0);
        int bestId = 0, bestArea = 0, id = 0, n = w * h;
        for (int s = 0; s < n; s++) {
            if (mask[s] == 0 || labels[s] != 0) continue;
            id++;
            int sp = 0, area = 0;
            stack[sp++] = s; labels[s] = id;
            while (sp > 0) {
                int p = stack[--sp]; area++;
                int x = p % w;
                if (x > 0 && mask[p - 1] != 0 && labels[p - 1] == 0) { labels[p - 1] = id; stack[sp++] = p - 1; }
                if (x < w - 1 && mask[p + 1] != 0 && labels[p + 1] == 0) { labels[p + 1] = id; stack[sp++] = p + 1; }
                if (p >= w && mask[p - w] != 0 && labels[p - w] == 0) { labels[p - w] = id; stack[sp++] = p - w; }
                if (p < w * (h - 1) && mask[p + w] != 0 && labels[p + w] == 0) { labels[p + w] = id; stack[sp++] = p + w; }
            }
            if (area > bestArea) { bestArea = area; bestId = id; }
        }
        if (bestId == 0) return null;
        Component c = new Component();
        long area = 0;
        double sx = 0, sy = 0;
        c.minx = w; c.maxx = -1; c.miny = h; c.maxy = -1;
        for (int y = 0; y < h; y++) {
            int lo = -1, hi = -1, row = y * w;
            for (int x = 0; x < w; x++) if (labels[row + x] == bestId) { if (lo < 0) lo = x; hi = x; }
            if (lo < 0) continue;
            int len = hi - lo + 1;
            area += len; sx += ((lo + hi) / 2.0) * len; sy += (double) y * len;
            if (lo < c.minx) c.minx = lo;
            if (hi > c.maxx) c.maxx = hi;
            if (y < c.miny) c.miny = y;
            c.maxy = y;
        }
        c.area = (int) area;
        c.cx = (float) (sx / area);
        c.cy = (float) (sy / area);
        return c;
    }
}
