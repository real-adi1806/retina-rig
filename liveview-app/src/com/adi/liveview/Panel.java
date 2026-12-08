package com.adi.liveview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.Consumer;

/** The control column: readouts, stop, focus, exposure, capture. Builds its views in code. */
final class Panel {
    private static final int TEXT = Color.rgb(220, 224, 228), DIM = Color.rgb(140, 148, 158), BTN = Color.rgb(42, 47, 54);
    private static final int[] STOPS = {9, 7, 5, 3};

    final ScrollView scroll;
    final TextView status, camText, zoomLabel, focusLabel, evLabel, isoLabel, shutterLabel;
    final SeekBar zoomSeek, focusSeek, evSeek, isoSeek, shutterSeek;
    final Button zoomMinus, zoomPlus, focusMinus, focusPlus, modeButton, lockButton, captureButton, recordButton, resetButton, rotateButton;
    final LinearLayout autoGroup, manualGroup;
    Consumer<Integer> onStop = mm -> { };

    private final Context ctx;
    private final float dp;
    private final TextView quality, focusText, brightText, glareText, centreText, warnText;
    private final Bar focusBar;
    private final Button[] stopButtons = new Button[STOPS.length];

    Panel(Context c) {
        ctx = c;
        dp = c.getResources().getDisplayMetrics().density;
        scroll = new ScrollView(c);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = px(12);
        col.setPadding(pad, pad, pad, pad);
        scroll.addView(col);

        TextView banner = text(14, OverlayView.AMBER);
        banner.setText("Model eye only. Not a medical device.");
        banner.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(banner);

        quality = text(22, TEXT); quality.setTypeface(Typeface.DEFAULT_BOLD); quality.setText("Quality: waiting");
        col.addView(quality, gap(6));
        focusBar = new Bar(c);
        col.addView(focusBar, new LinearLayout.LayoutParams(-1, px(14)));
        focusText = text(14, TEXT); col.addView(focusText);
        brightText = text(14, TEXT); col.addView(brightText);
        glareText = text(14, TEXT); col.addView(glareText);
        centreText = text(14, TEXT); col.addView(centreText);
        warnText = text(13, OverlayView.AMBER); col.addView(warnText);
        camText = text(13, DIM); col.addView(camText);

        col.addView(heading("Pupil stop (tags every capture)"), gap(12));
        LinearLayout stops = new LinearLayout(c);
        for (int i = 0; i < STOPS.length; i++) {
            final int mm = STOPS[i];
            stopButtons[i] = button(mm + " mm");
            stopButtons[i].setOnClickListener(v -> onStop.accept(mm));
            stops.addView(stopButtons[i], weight());
        }
        col.addView(stops);

        zoomLabel = heading("Zoom");
        col.addView(zoomLabel, gap(12));
        zoomMinus = button("\u2212"); zoomPlus = button("+");
        zoomSeek = new SeekBar(c);
        col.addView(row(zoomMinus, zoomSeek, zoomPlus));

        focusLabel = heading("Focus");
        col.addView(focusLabel, gap(12));
        focusMinus = button("−"); focusPlus = button("+");
        focusSeek = new SeekBar(c);
        col.addView(row(focusMinus, focusSeek, focusPlus));

        modeButton = button("Exposure: auto");
        col.addView(modeButton, gap(12));
        autoGroup = new LinearLayout(c); autoGroup.setOrientation(LinearLayout.VERTICAL);
        evLabel = heading("Brightness"); evSeek = new SeekBar(c); lockButton = button("Lock exposure");
        autoGroup.addView(evLabel); autoGroup.addView(evSeek, tall()); autoGroup.addView(lockButton);
        col.addView(autoGroup);
        manualGroup = new LinearLayout(c); manualGroup.setOrientation(LinearLayout.VERTICAL);
        isoLabel = heading("ISO"); isoSeek = new SeekBar(c);
        shutterLabel = heading("Shutter"); shutterSeek = new SeekBar(c);
        manualGroup.addView(isoLabel); manualGroup.addView(isoSeek, tall());
        manualGroup.addView(shutterLabel); manualGroup.addView(shutterSeek, tall());
        col.addView(manualGroup);

        captureButton = button("Capture"); recordButton = button("Record");
        captureButton.setTextSize(18); recordButton.setTextSize(18);
        paint(captureButton, Color.rgb(31, 111, 235));
        LinearLayout act = new LinearLayout(c);
        act.addView(captureButton, new LinearLayout.LayoutParams(0, px(64), 1f));
        act.addView(recordButton, new LinearLayout.LayoutParams(0, px(64), 1f));
        col.addView(act, gap(14));

        resetButton = button("Reset best"); rotateButton = button("Rotate 180");
        LinearLayout util = new LinearLayout(c);
        util.addView(resetButton, weight()); util.addView(rotateButton, weight());
        col.addView(util, gap(6));

        status = text(13, DIM);
        col.addView(status, gap(8));
    }

    void showResult(Analyser.Result r) {
        if (!r.fieldFound) {
            quality.setText("Quality: no field");
            quality.setTextColor(OverlayView.AMBER);
            focusBar.set(0, false);
            focusText.setText(""); brightText.setText(""); glareText.setText(""); centreText.setText("");
            warnText.setText(r.warnings.isEmpty() ? "" : r.warnings.get(0));
            return;
        }
        quality.setText("Quality " + r.quality + (r.ready ? "   READY" : ""));
        quality.setTextColor(r.ready ? OverlayView.GREEN : TEXT);
        float rel = Float.isNaN(r.focusRel) ? 0 : r.focusRel;
        focusBar.set(rel, r.okFocus);
        focusText.setText(Float.isNaN(r.focusRaw) ? "Focus: not measured"
                : String.format(Locale.UK, "Focus %d%% of session best (%.0f of %.0f)%s", Math.round(rel * 100), r.focusRaw, r.focusBest,
                r.sweepSeen ? "" : ", sweep focus once"));
        focusText.setTextColor(r.okFocus ? OverlayView.GREEN : TEXT);
        brightText.setText(String.format(Locale.UK, "Brightness %.2f (aim %.2f to %.2f)", r.exposureMean, Analyser.EXPOSURE_OK_LOW, Analyser.EXPOSURE_OK_HIGH));
        brightText.setTextColor(r.okExposure ? OverlayView.GREEN : OverlayView.AMBER);
        glareText.setText(String.format(Locale.UK, "Glare %.2f%% of field (warn above %.1f%%)", r.glareFraction * 100, Analyser.GLARE_WARN * 100));
        glareText.setTextColor(r.glareWarn ? OverlayView.RED : OverlayView.GREEN);
        centreText.setText(r.okCentre ? "Centred" : String.format(Locale.UK, "Off centre by %d%% of the radius", Math.round(r.offDist * 100)));
        centreText.setTextColor(r.okCentre ? OverlayView.GREEN : OverlayView.AMBER);
        // Focus, brightness, glare and centring have their own coloured lines; only the field shape needs words here.
        warnText.setText(r.clipped ? "The field touches the frame edge. Move the camera back or re-centre."
                : !r.circular ? "The bright area is not circular." : "");
    }

    void showStop(Integer mm) {
        for (int i = 0; i < STOPS.length; i++) highlight(stopButtons[i], mm != null && mm == STOPS[i]);
    }

    void highlight(Button b, boolean on) {
        paint(b, on ? OverlayView.AMBER : BTN);
        b.setTextColor(on ? Color.BLACK : Color.WHITE);
    }

    void highlightRecording(boolean on) {
        paint(recordButton, on ? OverlayView.RED : BTN);
        if (!on) recordButton.setText("Record");
        captureButton.setEnabled(!on);
        captureButton.setAlpha(on ? 0.4f : 1f);
    }

    // ---- small builders ----

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(float sp, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(sp); t.setTextColor(color);
        return t;
    }

    private TextView heading(String s) {
        TextView t = text(14, TEXT);
        t.setText(s);
        return t;
    }

    private Button button(String label) {
        Button b = new Button(ctx);
        b.setText(label); b.setAllCaps(false); b.setTextColor(Color.WHITE); b.setTextSize(15);
        b.setMinHeight(px(48)); b.setMinimumHeight(px(48));
        paint(b, BTN);
        return b;
    }

    private void paint(View v, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(px(10));
        v.setBackground(g);
    }

    private LinearLayout row(Button minus, SeekBar seek, Button plus) {
        LinearLayout r = new LinearLayout(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(minus, new LinearLayout.LayoutParams(px(56), px(48)));
        r.addView(seek, new LinearLayout.LayoutParams(0, px(48), 1f));
        r.addView(plus, new LinearLayout.LayoutParams(px(56), px(48)));
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, px(48), 1f);
        p.setMargins(px(3), px(3), px(3), px(3));
        return p;
    }

    private LinearLayout.LayoutParams tall() { return new LinearLayout.LayoutParams(-1, px(44)); }

    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(top);
        return p;
    }

    /** Focus bar: fill = fraction of the session best, with a mark at the "ready" level. */
    private static final class Bar extends View {
        private final Paint p = new Paint();
        private float frac;
        private boolean ok;
        Bar(Context c) { super(c); }
        void set(float f, boolean good) { frac = Math.max(0, Math.min(1, f)); ok = good; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            p.setColor(Color.rgb(48, 54, 61)); c.drawRect(0, 0, w, h, p);
            p.setColor(ok ? OverlayView.GREEN : Color.rgb(88, 166, 255)); c.drawRect(0, 0, w * frac, h, p);
            p.setColor(Color.WHITE); float x = w * Analyser.FOCUS_READY; c.drawRect(x - 2, 0, x + 2, h, p);
        }
    }
}
