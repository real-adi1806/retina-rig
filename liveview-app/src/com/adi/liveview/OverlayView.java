package com.adi.liveview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Locale;

/** Draws the field circle, its centre, the frame centre and a centring arrow over the preview. */
final class OverlayView extends View {
    static final int GREEN = Color.rgb(63, 185, 80), AMBER = Color.rgb(227, 179, 65), RED = Color.rgb(248, 81, 73);

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), box = new Paint();
    private final float dp;
    private Analyser.Result res;
    private int relRot;

    OverlayView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        text.setTextSize(14 * dp);
        text.setFakeBoldText(true);
        box.setColor(Color.argb(170, 0, 0, 0));
    }

    void show(Analyser.Result r, int rotation) { res = r; relRot = rotation; invalidate(); }

    /**
     * Maps a point from the analysis frame (sensor orientation, size w by h) to fractions of the
     * displayed (and saved) image. out = {x fraction, y fraction}.
     */
    static void toDisplay(int rot, float w, float h, float x, float y, float[] out) {
        switch (rot) {
            case 90:  out[0] = (h - y) / h; out[1] = x / w; break;
            case 180: out[0] = (w - x) / w; out[1] = (h - y) / h; break;
            case 270: out[0] = y / h; out[1] = (w - x) / w; break;
            default:  out[0] = x / w; out[1] = y / h;
        }
    }

    @Override protected void onDraw(Canvas c) {
        int vw = getWidth(), vh = getHeight();
        float cx0 = vw / 2f, cy0 = vh / 2f;
        line.setStrokeWidth(1.5f * dp);
        line.setColor(Color.argb(115, 255, 255, 255));
        c.drawLine(cx0 - 16 * dp, cy0, cx0 + 16 * dp, cy0, line);
        c.drawLine(cx0, cy0 - 16 * dp, cx0, cy0 + 16 * dp, line);
        if (res == null || !res.fieldFound) {
            if (res != null) label(c, "No bright circular field found", 12 * dp, vh - 14 * dp, AMBER);
            return;
        }
        float[] p = new float[2];
        toDisplay(relRot, res.w, res.h, res.cx, res.cy, p);
        float fx = p[0] * vw, fy = p[1] * vh;
        boolean sideways = relRot == 90 || relRot == 270;
        float fr = res.r / (sideways ? res.h : res.w) * vw;
        int col = res.okCentre ? GREEN : AMBER;
        line.setColor(col);
        line.setStrokeWidth(2.5f * dp);
        c.drawCircle(fx, fy, fr, line);
        c.drawLine(fx - 12 * dp, fy, fx + 12 * dp, fy, line);
        c.drawLine(fx, fy - 12 * dp, fx, fy + 12 * dp, line);
        if (res.offDist > Analyser.CENTRE_OK) {
            arrow(c, cx0, cy0, fx, fy);
            float dx = (fx - cx0) / fr, dy = (fy - cy0) / fr;
            label(c, "Field is " + words(dx, dy) + " of centre. Aim along the arrow.", 12 * dp, vh - 14 * dp, AMBER);
        }
        if (res.glareWarn) label(c, String.format(Locale.UK, "Glare %.1f%% of field", res.glareFraction * 100), 12 * dp, 26 * dp, RED);
    }

    private static String words(float dx, float dy) {
        StringBuilder s = new StringBuilder();
        if (Math.abs(dx) > 0.03f) s.append(dx > 0 ? "right " : "left ").append(Math.round(Math.abs(dx) * 100)).append('%');
        if (Math.abs(dy) > 0.03f) {
            if (s.length() > 0) s.append(", ");
            s.append(dy > 0 ? "down " : "up ").append(Math.round(Math.abs(dy) * 100)).append('%');
        }
        return s.toString();
    }

    private void arrow(Canvas c, float x0, float y0, float x1, float y1) {
        line.setColor(AMBER);
        line.setStrokeWidth(3 * dp);
        c.drawLine(x0, y0, x1, y1, line);
        double a = Math.atan2(y1 - y0, x1 - x0);
        float head = 14 * dp;
        Path t = new Path();
        t.moveTo(x1, y1);
        t.lineTo((float) (x1 - head * Math.cos(a - 0.4)), (float) (y1 - head * Math.sin(a - 0.4)));
        t.lineTo((float) (x1 - head * Math.cos(a + 0.4)), (float) (y1 - head * Math.sin(a + 0.4)));
        t.close();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(AMBER);
        c.drawPath(t, fill);
    }

    private void label(Canvas c, String s, float x, float y, int color) {
        float w = text.measureText(s);
        c.drawRect(x - 5 * dp, y - 17 * dp, x + w + 5 * dp, y + 6 * dp, box);
        text.setColor(color);
        c.drawText(s, x, y, text);
    }
}
