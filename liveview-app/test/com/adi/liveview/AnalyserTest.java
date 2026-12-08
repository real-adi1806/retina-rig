package com.adi.liveview;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Runs the app's own Frames + Analyser on the simulated feed and checks it against ground truth,
 * with the same four checks and thresholds as liveview/test/run-test.mjs.
 * Usage: java AnalyserTest <frames.yuv> <truth.csv> <srcW> <srcH> <bin> <truthW> <label>
 */
public class AnalyserTest {
    static final double CENTRE_TOL = 0.05, DISC_TOL = 0.15, SPEARMAN_MIN = 0.8, LOW_SIGMA = 1.0, DISC_PASS = 0.95;

    public static void main(String[] a) throws Exception {
        String yuvPath = a[0], csvPath = a[1], label = a[6];
        int sw = Integer.parseInt(a[2]), sh = Integer.parseInt(a[3]), bin = Integer.parseInt(a[4]);
        double truthW = Double.parseDouble(a[5]);
        List<double[]> t = new ArrayList<>();
        for (String line : Files.readAllLines(Paths.get(csvPath))) {
            if (line.startsWith("frame")) continue;
            String[] p = line.split(",");
            double[] row = new double[p.length];
            for (int i = 0; i < p.length; i++) row[i] = Double.parseDouble(p[i]);
            t.add(row); // frame,fcx,fcy,fr,dx,dy,sigma,sharp,glare,gain,bright
        }
        int n = t.size(), aw = sw / bin, ah = sh / bin;
        double k = truthW / aw;
        int ySize = sw * sh, cSize = (sw / 2) * (sh / 2);
        byte[] y = new byte[ySize], u = new byte[cSize], v = new byte[cSize];
        float[] L = new float[aw * ah], G = new float[aw * ah];
        Analyser an = new Analyser();
        Analyser.Result[] out = new Analyser.Result[n];
        long nanos = 0;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(yuvPath), 1 << 20))) {
            for (int f = 0; f < n; f++) {
                in.readFully(y); in.readFully(u); in.readFully(v);
                long t0 = System.nanoTime();
                Frames.yuvToLumaGreen(y, sw, u, v, sw / 2, 1, sw, sh, bin, L, G);
                out[f] = an.analyse(L, G, aw, ah);
                nanos += System.nanoTime() - t0;
            }
        }

        double[] cErr = new double[n], rErr = new double[n];
        for (int i = 0; i < n; i++) {
            Analyser.Result m = out[i]; double[] g = t.get(i);
            if (!m.fieldFound) { cErr[i] = rErr[i] = Double.POSITIVE_INFINITY; continue; }
            cErr[i] = Math.hypot(m.cx * k - g[1], m.cy * k - g[2]) / g[3];
            rErr[i] = Math.abs(m.r * k - g[3]) / g[3];
        }
        double centreMax = max(cErr), rMax = max(rErr);

        List<Double> lowErr = new ArrayList<>();
        for (int i = 0; i < n; i++) if (t.get(i)[6] <= LOW_SIGMA) lowErr.add(discErr(out[i], t.get(i), k));
        long lowOk = lowErr.stream().filter(e -> e <= DISC_TOL).count();
        Collections.sort(lowErr);

        double[] fx = new double[n], shp = new double[n];
        for (int i = 0; i < n; i++) { fx[i] = Float.isNaN(out[i].focusRaw) ? 0 : out[i].focusRaw; shp[i] = t.get(i)[7]; }
        double rho = spearman(fx, shp);

        int tp = 0, fn = 0, fp = 0, tn = 0, edge = 0;
        for (int i = 0; i < n; i++) {
            boolean g = t.get(i)[8] > 0.5;
            boolean near = (i > 0 && (t.get(i - 1)[8] > 0.5) != g) || (i < n - 1 && (t.get(i + 1)[8] > 0.5) != g);
            if (near && i > 0 && i < n - 1) { edge++; continue; }
            boolean w = out[i].glareWarn;
            if (g) { if (w) tp++; else fn++; } else { if (w) fp++; else tn++; }
        }
        double[] ex = new double[n], br = new double[n];
        for (int i = 0; i < n; i++) { ex[i] = Float.isNaN(out[i].exposureMean) ? 0 : out[i].exposureMean; br[i] = t.get(i)[10]; }

        boolean c1 = centreMax < CENTRE_TOL, c2 = (double) lowOk / lowErr.size() >= DISC_PASS, c3 = rho > SPEARMAN_MIN, c4 = fn == 0 && fp == 0;
        boolean all = c1 && c2 && c3 && c4;
        System.out.printf(Locale.UK, "## %s (analysis %d by %d)%n%n", label, aw, ah);
        System.out.println("Overall: " + (all ? "PASS" : "FAIL") + "\n");
        System.out.println("| Check | Result | Numbers |\n|---|---|---|");
        System.out.printf(Locale.UK, "| Field centre error < 5%% of radius (all frames, max) | %s | max %.2f%%; radius error max %.2f%% |%n", pf(c1), centreMax * 100, rMax * 100);
        System.out.printf(Locale.UK, "| Optic disc within 15%% of radius, low-defocus frames (%d) | %s | %d/%d within; median %.1f%%, max %.1f%% |%n",
                lowErr.size(), pf(c2), lowOk, lowErr.size(), lowErr.get(lowErr.size() / 2) * 100, lowErr.get(lowErr.size() - 1) * 100);
        System.out.printf(Locale.UK, "| Focus rank correlation with sharpness > 0.8 | %s | Spearman %.3f over %d frames |%n", pf(c3), rho, n);
        System.out.printf(Locale.UK, "| Glare warning on in glare segment, off elsewhere | %s | glare frames warned %d/%d; others warned %d/%d; %d transition frames ignored |%n",
                pf(c4), tp, tp + fn, fp, fp + tn, edge);
        System.out.printf(Locale.UK, "%nExposure vs truth brightness, Spearman %.3f. Speed on this Mac (JVM, not the phone): %.2f ms per frame including the YUV conversion.%n%n",
                spearman(ex, br), nanos / 1e6 / n);
        System.exit(all ? 0 : 1);
    }

    static String pf(boolean b) { return b ? "PASS" : "FAIL"; }

    static double discErr(Analyser.Result m, double[] g, double k) {
        if (!m.discFound) return Double.POSITIVE_INFINITY;
        return Math.hypot(m.discX * k - g[4], m.discY * k - g[5]) / g[3];
    }

    static double max(double[] a) { double m = Double.NEGATIVE_INFINITY; for (double v : a) m = Math.max(m, v); return m; }

    static double[] rank(double[] a) {
        Integer[] idx = new Integer[a.length];
        for (int i = 0; i < a.length; i++) idx[i] = i;
        Arrays.sort(idx, Comparator.comparingDouble(i -> a[i]));
        double[] r = new double[a.length];
        for (int i = 0; i < idx.length;) {
            int j = i;
            while (j + 1 < idx.length && a[idx[j + 1]] == a[idx[i]]) j++;
            double avg = (i + j) / 2.0 + 1;
            for (int q = i; q <= j; q++) r[idx[q]] = avg;
            i = j + 1;
        }
        return r;
    }

    static double spearman(double[] x, double[] y) {
        double[] rx = rank(x), ry = rank(y);
        int n = x.length; double mx = 0, my = 0;
        for (int i = 0; i < n; i++) { mx += rx[i]; my += ry[i]; }
        mx /= n; my /= n;
        double sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < n; i++) { sxy += (rx[i] - mx) * (ry[i] - my); sxx += (rx[i] - mx) * (rx[i] - mx); syy += (ry[i] - my) * (ry[i] - my); }
        return sxy / Math.sqrt(sxx * syy);
    }
}
