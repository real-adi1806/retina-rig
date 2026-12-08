package com.adi.liveview;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** LiveView: the rig's camera screen. Preview with checks on the left, controls on the right. */
public class MainActivity extends Activity implements CameraController.Listener, SurfaceHolder.Callback {
    private static final float FOCUS_STEP = 0.05f, ZOOM_STEP = 0.1f;
    // Highest zoom offered. Above about this the Pixel 6 Pro hands over to its telephoto camera,
    // which is a different lens; the readout shows the active camera so a switch is visible.
    private static final float ZOOM_CAP = 6f;
    private static final int LOG_STEPS = 100;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private CameraController camera;
    private CameraController.Info info;
    private Settings settings;
    private Panel panel;
    private SurfaceView surface;
    private OverlayView overlay;
    private boolean resumed, surfaceReady, cameraOpen, recording;
    private int relRot;
    private volatile Analyser.Result last;
    private int lastIso;
    private long lastExpNs, recStart;
    private Uri videoUri;
    private Shot videoShot;
    private String version = "?";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("liveview", MODE_PRIVATE);
        setRequestedOrientation(prefs.getBoolean("reverse", false)
                ? ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException ignored) { }
        settings = Settings.load(prefs);
        camera = new CameraController(this, this);
        info = CameraController.probe(this);

        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout box = new FrameLayout(this);
        surface = new SurfaceView(this);
        overlay = new OverlayView(this);
        box.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        box.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        root.addView(box, new LinearLayout.LayoutParams(0, 0));
        panel = new Panel(this);
        root.addView(panel.scroll, new LinearLayout.LayoutParams(0, -1, 1f));
        root.addOnLayoutChangeListener((v, l, t, r, btm, ol, ot, or, ob) -> sizePreview(root, box));
        setContentView(root);
        wirePanel();

        if (info == null) { panel.status.setText("No rear camera found on this device."); return; }
        surface.getHolder().setFixedSize(info.preview.getWidth(), info.preview.getHeight());
        surface.getHolder().addCallback(this);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        }
    }

    /** Preview box: 4:3, as tall as the screen, at most 72% of the width. */
    private void sizePreview(LinearLayout root, View box) {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return;
        int pw = Math.min(Math.round(h * 4f / 3f), Math.round(w * 0.72f)), ph = Math.round(pw * 3f / 4f);
        ViewGroup.LayoutParams lp = box.getLayoutParams();
        if (lp.width == pw && lp.height == ph) return;
        lp.width = pw; lp.height = ph;
        box.post(box::requestLayout);
    }

    private void wirePanel() {
        panel.onStop = mm -> {
            settings = settings.withStop(mm.equals(settings.stopMm) ? null : mm);
            camera.update(settings);
            camera.resetFocusBest();
            panel.showStop(settings.stopMm);
            panel.status.setText(settings.stopMm == null ? "Stop cleared." : "Stop " + settings.stopMm + " mm. Focus best reset for this stop.");
        };
        panel.zoomSeek.setOnSeekBarChangeListener(new SeekAdapter(p -> setZoom(1f + p * ZOOM_STEP)));
        panel.zoomMinus.setOnClickListener(v -> setZoom(settings.zoom - ZOOM_STEP));
        panel.zoomPlus.setOnClickListener(v -> setZoom(settings.zoom + ZOOM_STEP));
        panel.focusSeek.setOnSeekBarChangeListener(new SeekAdapter(p -> setFocus(p * FOCUS_STEP)));
        panel.focusMinus.setOnClickListener(v -> setFocus(settings.focusD - FOCUS_STEP));
        panel.focusPlus.setOnClickListener(v -> setFocus(settings.focusD + FOCUS_STEP));
        panel.modeButton.setOnClickListener(v -> setManual(!settings.manualExposure));
        panel.evSeek.setOnSeekBarChangeListener(new SeekAdapter(p -> apply(settings.withEv(info.evMin + p))));
        panel.lockButton.setOnClickListener(v -> apply(settings.withAeLock(!settings.aeLock)));
        panel.isoSeek.setOnSeekBarChangeListener(new SeekAdapter(p -> apply(settings.withIso((int) Math.round(logValue(info.isoMin, isoTop(), p))))));
        panel.shutterSeek.setOnSeekBarChangeListener(new SeekAdapter(p -> apply(settings.withExposure(Math.round(logValue(expBottom(), expTop(), p))))));
        panel.captureButton.setOnClickListener(v -> capture());
        panel.recordButton.setOnClickListener(v -> toggleRecording());
        panel.resetButton.setOnClickListener(v -> { camera.resetFocusBest(); panel.status.setText("Focus best reset. Move through focus once."); });
        panel.rotateButton.setOnClickListener(v -> {
            prefs.edit().putBoolean("reverse", !prefs.getBoolean("reverse", false)).apply();
            recreate();
        });
    }

    private int isoTop() { return Math.min(info.isoMax, 6400); }
    private long expBottom() { return Math.max(info.expMin, 125_000L); }           // 1/8000 s
    private long expTop() { return Math.min(info.expMax, 250_000_000L); }          // 1/4 s
    private static double logValue(double lo, double hi, int p) { return lo * Math.pow(hi / lo, p / (double) LOG_STEPS); }
    private static int logStep(double lo, double hi, double v) {
        return (int) Math.round(LOG_STEPS * Math.log(Math.max(lo, Math.min(hi, v)) / lo) / Math.log(hi / lo));
    }

    private void setFocus(float d) {
        float max = info.maxFocusD;
        apply(settings.withFocus(Math.round(Math.max(0, Math.min(max, d)) / FOCUS_STEP) * FOCUS_STEP));
    }

    private float zoomCap() { return Math.min(info.zoomMax, ZOOM_CAP); }

    private void setZoom(float z) {
        apply(settings.withZoom(Math.round(Math.max(1f, Math.min(zoomCap(), z)) / ZOOM_STEP) * ZOOM_STEP));
    }

    private void setManual(boolean manual) {
        if (manual && !info.manualSensor) { panel.status.setText("This camera has no manual exposure."); return; }
        Settings s = settings.withManual(manual);
        if (manual && lastIso > 0 && lastExpNs > 0) s = s.withIso(lastIso).withExposure(lastExpNs); // start from what auto chose
        apply(s);
    }

    private void apply(Settings s) {
        settings = s;
        camera.update(s);
        refreshControls();
    }

    /** Puts every control in line with the current settings. */
    private void refreshControls() {
        if (info == null) return;
        Settings s = settings;
        panel.zoomSeek.setMax(Math.round((zoomCap() - 1f) / ZOOM_STEP));
        panel.zoomSeek.setProgress(Math.round((s.zoom - 1f) / ZOOM_STEP));
        panel.zoomLabel.setText(String.format(Locale.UK, "Zoom %.1fx", s.zoom));
        panel.focusSeek.setMax(Math.round(info.maxFocusD / FOCUS_STEP));
        panel.focusSeek.setProgress(Math.round(s.focusD / FOCUS_STEP));
        String mm = s.focusD < 0.01f ? "infinity" : "about " + Math.round(1000 / s.focusD) + " mm";
        panel.focusLabel.setText(String.format(Locale.UK, "Focus %.2f D (%s)%s", s.focusD, mm,
                "approximate".equals(info.calibration) || "calibrated".equals(info.calibration) ? "" : ", units uncalibrated"));
        panel.modeButton.setText(s.manualExposure ? "Exposure: manual" : "Exposure: auto");
        panel.autoGroup.setVisibility(s.manualExposure ? View.GONE : View.VISIBLE);
        panel.manualGroup.setVisibility(s.manualExposure ? View.VISIBLE : View.GONE);
        panel.evSeek.setMax(info.evMax - info.evMin);
        panel.evSeek.setProgress(s.ev - info.evMin);
        panel.evLabel.setText(String.format(Locale.UK, "Brightness %+.1f EV", s.ev * info.evStep));
        panel.lockButton.setText(s.aeLock ? "Exposure locked (tap to unlock)" : "Lock exposure");
        panel.highlight(panel.lockButton, s.aeLock);
        panel.isoSeek.setMax(LOG_STEPS);
        panel.isoSeek.setProgress(logStep(info.isoMin, isoTop(), s.iso));
        panel.isoLabel.setText("ISO " + s.iso);
        panel.shutterSeek.setMax(LOG_STEPS);
        panel.shutterSeek.setProgress(logStep(expBottom(), expTop(), s.exposureNs));
        panel.shutterLabel.setText("Shutter " + shutter(s.exposureNs));
        panel.showStop(s.stopMm);
    }

    static String shutter(long ns) {
        if (ns <= 0) return "?";
        return ns >= 500_000_000L ? String.format(Locale.UK, "%.1f s", ns / 1e9) : "1/" + Math.round(1e9 / ns) + " s";
    }

    // ---- lifecycle and surface ----

    @Override protected void onResume() { super.onResume(); resumed = true; hideBars(); refreshControls(); tryOpen(); }

    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.hide(WindowInsets.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override protected void onPause() {
        resumed = false;
        closeCamera();
        settings.save(prefs);
        super.onPause();
    }

    @Override protected void onDestroy() { io.shutdown(); super.onDestroy(); }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) hideBars();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) tryOpen();
        else panel.status.setText("LiveView needs the camera. Allow it in Settings, Apps, LiveView, Permissions.");
    }

    @Override public void surfaceCreated(SurfaceHolder h) { }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hgt) {
        surfaceReady = w == info.preview.getWidth() && hgt == info.preview.getHeight();
        tryOpen();
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; closeCamera(); }

    private void tryOpen() {
        if (cameraOpen || !resumed || !surfaceReady || info == null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        cameraOpen = true;
        camera.open(surface.getHolder().getSurface(), info, getDisplay().getRotation() * 90, settings);
    }

    private void closeCamera() {
        if (!cameraOpen) return;
        cameraOpen = false;
        camera.close();
    }

    // ---- capture and recording ----

    private String newBase(int n, long t) {
        return String.format(Locale.UK, "LV-%04d-%s%s", n, Saver.stamp(t), settings.stopMm == null ? "" : "-" + settings.stopMm + "mm");
    }

    private int nextShot() {
        int n = prefs.getInt("shot", 0) + 1;
        prefs.edit().putInt("shot", n).apply();
        return n;
    }

    private void capture() {
        if (!cameraOpen || recording) return;
        long t = System.currentTimeMillis();
        int n = nextShot();
        Shot shot = new Shot(n, newBase(n, t), t, settings, last, relRot, info.calibration);
        if (camera.capture(shot)) panel.status.setText("Taking shot " + n + "...");
    }

    private void toggleRecording() {
        if (!cameraOpen) return;
        if (recording) { camera.stopRecording(); panel.recordButton.setEnabled(false); return; }
        long t = System.currentTimeMillis();
        int n = nextShot();
        videoShot = new Shot(n, newBase(n, t), t, settings, last, relRot, info.calibration);
        videoUri = Saver.newVideo(this, videoShot.base);
        if (videoUri == null) { panel.status.setText("Could not create the video file."); return; }
        try {
            ParcelFileDescriptor fd = Saver.openForWrite(this, videoUri);
            panel.recordButton.setEnabled(false);
            camera.startRecording(fd);
        } catch (java.io.IOException e) {
            Saver.finishVideo(this, videoUri, false);
            panel.status.setText("Could not open the video file: " + e.getMessage());
        }
    }

    private final Runnable recTick = new Runnable() {
        @Override public void run() {
            if (!recording) return;
            long s = (System.currentTimeMillis() - recStart) / 1000;
            panel.recordButton.setText(String.format(Locale.UK, "Stop  %d:%02d", s / 60, s % 60));
            ui.postDelayed(this, 1000);
        }
    };

    // ---- camera callbacks (camera or analysis thread) ----

    @Override public void onReady(CameraController.Info i, int rot) {
        relRot = rot;
        ui.post(() -> panel.status.setText(String.format(Locale.UK, "Camera ready. Still %dx%d, video %dx%d, checks %dx%d.",
                i.jpeg.getWidth(), i.jpeg.getHeight(), i.record.getWidth(), i.record.getHeight(),
                i.analysisSrc.getWidth() / i.bin, i.analysisSrc.getHeight() / i.bin)));
    }

    @Override public void onFrame(Analyser.Result r) {
        last = r;
        ui.post(() -> { overlay.show(r, relRot); panel.showResult(r); });
    }

    @Override public void onCameraValues(float focusD, int iso, long expNs, String physicalId) {
        lastIso = iso; lastExpNs = expNs;
        ui.post(() -> panel.camText.setText(String.format(Locale.UK, "Camera %s: ISO %d, %s, focus %.2f D",
                physicalId == null ? "" : physicalId, iso, shutter(expNs), focusD)));
    }

    @Override public void onStill(Shot shot, CameraController.Reported rep, byte[] jpeg) {
        io.execute(() -> {
            String msg;
            try {
                Saver.saveJpeg(this, shot.base, jpeg);
                Saver.saveJson(this, shot.base, Saver.sidecar(shot, rep, shot.base + ".jpg", version));
                msg = "Saved shot " + shot.number + ": " + Saver.PICTURES + shot.base + ".jpg";
            } catch (Exception e) {
                msg = "Saving shot " + shot.number + " failed: " + e.getMessage();
            }
            String m = msg;
            ui.post(() -> panel.status.setText(m));
        });
    }

    @Override public void onRecording(boolean on, String error) {
        ui.post(() -> {
            panel.recordButton.setEnabled(true);
            if (on) {
                recording = true; recStart = System.currentTimeMillis();
                panel.highlightRecording(true);
                panel.status.setText(error != null ? error : "Recording to " + Saver.MOVIES + videoShot.base + ".mp4");
                ui.post(recTick);
                return;
            }
            boolean wasRecording = recording;
            recording = false;
            panel.highlightRecording(false);
            if (videoUri == null) return;
            Uri u = videoUri; Shot s = videoShot; boolean keep = wasRecording && error == null;
            videoUri = null;
            io.execute(() -> {
                Saver.finishVideo(this, u, keep);
                try { if (keep) Saver.saveJson(this, s.base, Saver.sidecar(s, null, s.base + ".mp4", version)); }
                catch (Exception e) { ui.post(() -> panel.status.setText("Clip saved, sidecar failed: " + e.getMessage())); return; }
                ui.post(() -> panel.status.setText(keep ? "Saved clip: " + Saver.MOVIES + s.base + ".mp4" : (error != null ? error : "Clip discarded.")));
            });
        });
    }

    @Override public void onError(String message) { ui.post(() -> panel.status.setText(message)); }

    /** SeekBar listener that only reacts to the user's own moves. */
    private static final class SeekAdapter implements SeekBar.OnSeekBarChangeListener {
        interface OnMove { void move(int progress); }
        private final OnMove f;
        SeekAdapter(OnMove f) { this.f = f; }
        @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { if (fromUser) f.move(p); }
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }
}
