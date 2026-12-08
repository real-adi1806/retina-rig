package com.adi.liveview;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Per-frame image checks, ported line for line from liveview/js/analyse.js and imgproc.js.
 * Plain Java with no Android imports, so the Mac test (test/AnalyserTest.java) runs the same code.
 * Inputs are two planes in 0..1: L (luma) and G (green). Coordinates are analysis pixels.
 */
public final class Analyser {

    // Constants, same names and values as C in analyse.js.
    static final float FIELD_THR_FACTOR = 0.5f;
    static final float MIN_FIELD_FRACTION = 0.02f;
    static final float INNER_RADIUS = 0.9f;
    static final float SAT_LEVEL = 245f / 255f;
    static final int SAT_GROW_MIN = 3;
    static final float SAT_GROW_RADIUS = 0.2f;
    public static final float GLARE_WARN = 0.004f;
    public static final float GLARE_ZERO = 0.01f;
    static final float EXPOSURE_LOW = 0.2f, EXPOSURE_HIGH = 0.7f;
    public static final float EXPOSURE_OK_LOW = 0.25f, EXPOSURE_OK_HIGH = 0.65f;
    public static final float CENTRE_OK = 0.12f;
    static final float CENTRE_ZERO = 0.62f;
    public static final float FOCUS_READY = 0.8f;
    static final float SWEEP_RATIO = 1.4f;
    static final float DISC_SIGMA = 0.07f;
    static final float DISC_MIN_CONTRAST = 0.2f;
    static final float EMA_ALPHA = 0.4f;

    /** One frame's result. NaN means "not measured on this frame". */
    public static final class Result {
        public int w, h;
        public boolean fieldFound, clipped, circular;
        public float cx, cy, r, otsu, threshold;
        public float offDx = Float.NaN, offDy = Float.NaN, offDist = Float.NaN;
        public float focusRaw = Float.NaN, focusSmooth = Float.NaN, focusBest, focusRel = Float.NaN;
        public boolean sweepSeen;
        public float exposureMean = Float.NaN, exposureMedian = Float.NaN;
        public float glareFraction = Float.NaN;
        public boolean glareWarn;
        public boolean discFound;
        public float discX, discY, discContrast;
        public int quality;
        public boolean ready;
        public boolean okFocus, okCentre, okGlare, okExposure, okField;
        public final List<String> warnings = new ArrayList<>();
    }

    private int w, h;
    private float[] discMap, sat, blA, blB, blT;
    private byte[] mask, nearMask;
    private int[] labels, stack;
    private final int[] hist = new int[256], hist2 = new int[256];

    // Session state, as sess in analyse.js.
    private float best = 0, min = Float.POSITIVE_INFINITY, ema = Float.NaN;
    private int valid = 0;

    public synchronized void reset() {
        best = 0; min = Float.POSITIVE_INFINITY; ema = Float.NaN; valid = 0;
    }

    private void alloc(int nw, int nh) {
        w = nw; h = nh;
        int n = w * h;
        discMap = new float[n]; sat = new float[n];
        blA = new float[n]; blB = new float[n]; blT = new float[n];
        mask = new byte[n]; nearMask = new byte[n];
        labels = new int[n]; stack = new int[n];
    }

    /** L and G hold w*h values in 0..1. The arrays are read, never written. */
    public synchronized Result analyse(float[] L, float[] G, int width, int height) {
        if (width != w || height != h || mask == null) alloc(width, height);
        final int n = w * h;
        Arrays.fill(hist, 0);
        for (int i = 0; i < n; i++) hist[binOf(L[i])]++;

        Result res = new Result();
        res.w = w; res.h = h; res.focusBest = best;

        float otsu = ImgProc.otsu(hist, n) / 255f;
        float thr = Math.max(0.03f, otsu * FIELD_THR_FACTOR);
        for (int i = 0; i < n; i++) mask[i] = (byte) (L[i] > thr ? 1 : 0);
        ImgProc.Component comp = ImgProc.largestComponent(mask, w, h, labels, stack);
        if (comp == null || comp.area < MIN_FIELD_FRACTION * n) {
            res.warnings.add("No bright circular field found. Check the lens distance and the light.");
            return res;
        }
        float r = (float) Math.sqrt(comp.area / Math.PI);
        float cx = comp.cx, cy = comp.cy;
        float bboxR = ((comp.maxx - comp.minx + 1) + (comp.maxy - comp.miny + 1)) / 4f;
        boolean clipped = comp.minx <= 1 || comp.maxx >= w - 2 || comp.miny <= 1 || comp.maxy >= h - 2;
        boolean circular = r / bboxR > 0.85f;
        res.fieldFound = true; res.cx = cx; res.cy = cy; res.r = r;
        res.clipped = clipped; res.circular = circular; res.otsu = otsu; res.threshold = thr;
        if (clipped) res.warnings.add("The field touches the edge of the frame. Move the camera back or re-centre.");

        // Inner (eroded) field: statistics, glare, saturation neighbourhood.
        float ri = INNER_RADIUS * r, ri2 = ri * ri;
        int y0 = Math.max(1, (int) Math.floor(cy - ri)), y1 = Math.min(h - 2, (int) Math.ceil(cy + ri));
        int x0 = Math.max(1, (int) Math.floor(cx - ri)), x1 = Math.min(w - 2, (int) Math.ceil(cx + ri));
        Arrays.fill(hist2, 0);
        Arrays.fill(sat, 0f);
        int cnt = 0, satCnt = 0;
        double sumL = 0;
        for (int y = y0; y <= y1; y++) {
            float dy = y - cy;
            for (int x = x0; x <= x1; x++) {
                float dx = x - cx;
                if (dx * dx + dy * dy > ri2) continue;
                int i = y * w + x;
                cnt++; sumL += L[i]; hist2[binOf(L[i])]++;
                if (G[i] >= SAT_LEVEL) { sat[i] = 1f; satCnt++; }
            }
        }
        if (cnt < 100) { res.warnings.add("Field too small to analyse."); return res; }
        float meanL = (float) (sumL / cnt);
        int acc = 0, medBin = 0;
        for (int i = 0; i < 256; i++) { acc += hist2[i]; if (acc >= cnt / 2.0) { medBin = i; break; } }
        float median = medBin / 255f;
        float glareFrac = (float) satCnt / cnt;
        res.exposureMean = meanL; res.exposureMedian = median;
        res.glareFraction = glareFrac; res.glareWarn = glareFrac > GLARE_WARN;

        // Saturation neighbourhood (excluded from focus and disc search).
        boolean haveNear = satCnt > 0;
        if (haveNear) {
            int k = Math.max(SAT_GROW_MIN, Math.round(SAT_GROW_RADIUS * r));
            float[] near = ImgProc.boxBlur(sat, w, h, k, 1, blA, blB, blT);
            for (int i = 0; i < n; i++) nearMask[i] = (byte) (near[i] > 1e-4f ? 1 : 0);
        }

        // Focus: variance of the Laplacian of the green channel, divided by mean green squared.
        double s1 = 0, s2 = 0, sg = 0;
        int fc = 0;
        for (int y = y0; y <= y1; y++) {
            float dy = y - cy;
            for (int x = x0; x <= x1; x++) {
                float dx = x - cx;
                if (dx * dx + dy * dy > ri2) continue;
                int i = y * w + x;
                if (haveNear && nearMask[i] != 0) continue;
                float lap = 4 * G[i] - G[i - 1] - G[i + 1] - G[i - w] - G[i + w];
                s1 += lap; s2 += lap * lap; sg += G[i]; fc++;
            }
        }
        if (fc > 100) {
            double m = s1 / fc, v = s2 / fc - m * m, mg = sg / fc;
            float raw = (float) ((v / (mg * mg + 1e-6)) * 1000);
            ema = Float.isNaN(ema) ? raw : ema + EMA_ALPHA * (raw - ema);
            valid++;
            if (raw > best) best = raw;
            if (ema < min) min = ema;
            res.focusRaw = raw; res.focusSmooth = ema; res.focusBest = best;
            res.focusRel = best > 0 ? raw / best : Float.NaN;
            res.sweepSeen = best > min * SWEEP_RATIO;
        }

        // Optic disc estimate: brightest blob of a heavily blurred brightness map.
        Arrays.fill(discMap, median);
        for (int y = y0; y <= y1; y++) {
            float dy = y - cy;
            for (int x = x0; x <= x1; x++) {
                float dx = x - cx;
                if (dx * dx + dy * dy > ri2) continue;
                int i = y * w + x;
                if (!(haveNear && nearMask[i] != 0)) discMap[i] = L[i];
            }
        }
        int kD = ImgProc.kForSigma(Math.max(1.5f, DISC_SIGMA * r), 3);
        float[] blurred = ImgProc.boxBlur(discMap, w, h, kD, 3, blA, blB, blT);
        float peak = -1, px = 0, py = 0, rs2 = (0.8f * r) * (0.8f * r);
        for (int y = y0; y <= y1; y++) {
            float dy = y - cy;
            for (int x = x0; x <= x1; x++) {
                float dx = x - cx;
                if (dx * dx + dy * dy > rs2) continue;
                float v = blurred[y * w + x];
                if (v > peak) { peak = v; px = x; py = y; }
            }
        }
        float contrast = (peak - median) / Math.max(median, 0.02f);
        res.discFound = contrast >= DISC_MIN_CONTRAST;
        res.discX = px; res.discY = py; res.discContrast = contrast;

        scoreAndWarn(res, meanL, glareFrac);
        return res;
    }

    /** Guidance, scores and readiness (the tail of analyse.js). */
    private void scoreAndWarn(Result res, float meanL, float glareFrac) {
        float r = res.r;
        float dxn = (res.cx - (w - 1) / 2f) / r, dyn = (res.cy - (h - 1) / 2f) / r;
        float dist = (float) Math.hypot(dxn, dyn);
        res.offDx = dxn; res.offDy = dyn; res.offDist = dist;
        boolean centreOk = dist <= CENTRE_OK;
        float centreScore = clamp01(1 - Math.max(0, dist - CENTRE_OK) / (CENTRE_ZERO - CENTRE_OK));
        float glareScore = clamp01(1 - glareFrac / GLARE_ZERO);
        float expoScore = 1;
        if (meanL < EXPOSURE_OK_LOW) expoScore = clamp01((meanL - 0.08f) / (EXPOSURE_OK_LOW - 0.08f));
        else if (meanL > EXPOSURE_OK_HIGH) expoScore = clamp01((0.9f - meanL) / (0.9f - EXPOSURE_OK_HIGH));
        boolean expoOk = meanL >= EXPOSURE_OK_LOW && meanL <= EXPOSURE_OK_HIGH;
        float focusRel = Float.isNaN(res.focusRel) ? 0 : res.focusRel;
        float focusScore = clamp01(focusRel);
        res.quality = Math.round(100 * (0.4f * focusScore + 0.2f * centreScore + 0.2f * glareScore + 0.2f * expoScore));

        if (!centreOk) res.warnings.add("Field is off centre.");
        if (res.glareWarn) res.warnings.add(String.format(java.util.Locale.UK,
                "Glare: bright reflections cover %.1f%% of the field. Tilt the rig slightly.", glareFrac * 100));
        if (meanL < EXPOSURE_LOW) res.warnings.add("Image is dim.");
        else if (meanL > EXPOSURE_HIGH) res.warnings.add("Image is too bright.");
        if (!res.circular && !res.clipped) res.warnings.add("The bright area is not circular.");
        boolean focusOk = !Float.isNaN(res.focusRel) && focusRel >= FOCUS_READY && res.sweepSeen && valid >= 15;
        if (!focusOk) res.warnings.add(res.sweepSeen
                ? "Out of focus. Adjust until the focus bar reaches the best mark."
                : "Focus not yet calibrated: move through focus once.");
        res.okFocus = focusOk; res.okCentre = centreOk; res.okGlare = !res.glareWarn;
        res.okExposure = expoOk; res.okField = !res.clipped && res.circular;
        res.ready = focusOk && centreOk && !res.glareWarn && expoOk && !res.clipped && res.circular;
    }

    private static int binOf(float v) {
        int b = (int) (v * 255);
        return b < 0 ? 0 : b > 255 ? 255 : b;
    }

    static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
}
