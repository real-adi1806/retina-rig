package com.adi.liveview;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Owns the rear camera: preview, a small YUV stream for the checks, full-res JPEG stills and video. */
final class CameraController {

    interface Listener {
        void onReady(Info info, int relRot);
        void onFrame(Analyser.Result r);
        void onCameraValues(float focusD, int iso, long exposureNs, String physicalId);
        void onStill(Shot shot, Reported rep, byte[] jpeg);
        void onRecording(boolean on, String error);
        void onError(String message);
    }

    /** What this camera can do, read once on open. */
    static final class Info {
        String id;
        float maxFocusD;
        String calibration;
        int evMin, evMax;
        float evStep;
        boolean manualSensor;
        int isoMin, isoMax;
        long expMin, expMax;
        int sensorOrientation;
        Size preview, analysisSrc, jpeg, record;
        int bin;
        float zoomMax = 1;
        android.graphics.Rect active;
        int maxAeRegions;
    }

    /** Camera values reported for a still, as the camera says it took it. */
    static final class Reported {
        final float focusD; final int iso; final long exposureNs; final int width, height; final String physicalId;
        Reported(float focusD, int iso, long exposureNs, int width, int height, String physicalId) {
            this.focusD = focusD; this.iso = iso; this.exposureNs = exposureNs; this.width = width; this.height = height;
            this.physicalId = physicalId;
        }
    }

    private static final long ANALYSIS_GAP_MS = 66;      // about 15 checks per second
    private static final int ANALYSIS_MIN_W = 320;
    private static final int PREVIEW_MAX_W = 1440, RECORD_MAX_W = 1440;
    private static final float METER_FRACTION = 0.35f;     // share of the visible width and height used for exposure

    private final Context ctx;
    private final Listener out;
    private final Analyser analyser = new Analyser();
    private HandlerThread camThread, anaThread;
    private Handler cam, ana;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader yuvReader, jpegReader;
    private Surface preview;
    private Info info;
    private volatile Settings settings = Settings.defaults();
    private int relRot;
    private MediaRecorder recorder;
    private ParcelFileDescriptor recFd;
    private boolean recording, recorderStarted, yuvWhileRecording = true;
    private Shot pendingShot;
    private byte[] pendingJpeg;
    private Reported pendingRep;
    private long lastAnalysis, lastValues;
    private byte[] yBuf = new byte[0], uBuf = new byte[0], vBuf = new byte[0];
    private float[] lum = new float[0], green = new float[0];

    CameraController(Context ctx, Listener out) { this.ctx = ctx; this.out = out; }

    void resetFocusBest() { analyser.reset(); }

    void update(Settings s) {
        settings = s;
        if (cam != null) cam.post(this::repeat);
    }

    /** Reads the rear camera's limits and picks stream sizes. Null if there is no rear camera. */
    static Info probe(Context c) {
        try { return readInfo(c.getSystemService(CameraManager.class)); }
        catch (CameraAccessException | RuntimeException e) { return null; }
    }

    /** displayDegrees: the screen's rotation (0, 90, 180, 270). */
    @SuppressLint("MissingPermission")
    void open(Surface previewSurface, Info cameraInfo, int displayDegrees, Settings s) {
        close();
        preview = previewSurface; info = cameraInfo; settings = s;
        relRot = (info.sensorOrientation - displayDegrees + 360) % 360; // rear camera
        camThread = new HandlerThread("camera"); camThread.start(); cam = new Handler(camThread.getLooper());
        anaThread = new HandlerThread("analysis"); anaThread.start(); ana = new Handler(anaThread.getLooper());
        CameraManager cm = ctx.getSystemService(CameraManager.class);
        try {
            yuvReader = ImageReader.newInstance(info.analysisSrc.getWidth(), info.analysisSrc.getHeight(), ImageFormat.YUV_420_888, 3);
            yuvReader.setOnImageAvailableListener(this::onYuv, ana);
            jpegReader = ImageReader.newInstance(info.jpeg.getWidth(), info.jpeg.getHeight(), ImageFormat.JPEG, 2);
            jpegReader.setOnImageAvailableListener(this::onJpeg, cam);
            cm.openCamera(info.id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { device = d; out.onReady(info, relRot); createSession(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); device = null; out.onError("Camera disconnected. Another app may have taken it."); }
                @Override public void onError(CameraDevice d, int e) { d.close(); device = null; out.onError("Camera error " + e + "."); }
            }, cam);
        } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
            out.onError("Could not open the camera: " + e.getMessage());
        }
    }

    void close() {
        if (recording) finishRecording();
        if (session != null) { try { session.close(); } catch (RuntimeException ignored) { } session = null; }
        if (device != null) { device.close(); device = null; }
        if (yuvReader != null) { yuvReader.close(); yuvReader = null; }
        if (jpegReader != null) { jpegReader.close(); jpegReader = null; }
        if (camThread != null) { camThread.quitSafely(); camThread = null; cam = null; }
        if (anaThread != null) { anaThread.quitSafely(); anaThread = null; ana = null; }
        pendingShot = null; pendingJpeg = null; pendingRep = null;
    }

    private static Info readInfo(CameraManager cm) throws CameraAccessException {
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics c = cm.getCameraCharacteristics(id);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
            Info i = new Info();
            i.id = id;
            Float minF = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            i.maxFocusD = minF == null ? 0 : minF;
            Integer cal = c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            i.calibration = cal == null ? "unknown" : cal == 2 ? "calibrated" : cal == 1 ? "approximate" : "uncalibrated";
            Range<Integer> ev = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            i.evMin = ev.getLower(); i.evMax = ev.getUpper();
            i.evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP).floatValue();
            int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            for (int cap : caps) if (cap == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) i.manualSensor = true;
            Range<Integer> iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            Range<Long> exp = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (iso != null) { i.isoMin = iso.getLower(); i.isoMax = iso.getUpper(); }
            if (exp != null) { i.expMin = exp.getLower(); i.expMax = exp.getUpper(); }
            if (iso == null || exp == null) i.manualSensor = false;
            i.sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            Range<Float> zr = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (zr != null) i.zoomMax = zr.getUpper();
            i.active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Integer regions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
            i.maxAeRegions = regions == null ? 0 : regions;
            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            i.preview = pick43(map.getOutputSizes(android.view.SurfaceHolder.class), 0, PREVIEW_MAX_W, true);
            i.record = pick43(map.getOutputSizes(MediaRecorder.class), 0, RECORD_MAX_W, true);
            i.jpeg = pick43(map.getOutputSizes(ImageFormat.JPEG), 0, Integer.MAX_VALUE, true);
            i.analysisSrc = pick43(map.getOutputSizes(ImageFormat.YUV_420_888), ANALYSIS_MIN_W, Integer.MAX_VALUE, false);
            i.bin = Math.max(1, i.analysisSrc.getWidth() / ANALYSIS_MIN_W);
            return i;
        }
        return null;
    }

    /** A 4:3 size with width in [minW, maxW]: the largest, or the smallest. Falls back to the first size. */
    private static Size pick43(Size[] sizes, int minW, int maxW, boolean largest) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() * 3 != s.getHeight() * 4 || s.getWidth() < minW || s.getWidth() > maxW) continue;
            if (best == null || (largest ? s.getWidth() > best.getWidth() : s.getWidth() < best.getWidth())) best = s;
        }
        return best != null ? best : sizes[0];
    }

    private void createSession() {
        if (device == null) return;
        List<OutputConfiguration> outs = new ArrayList<>();
        outs.add(new OutputConfiguration(preview));
        boolean withYuv = !recording || yuvWhileRecording;
        if (withYuv) outs.add(new OutputConfiguration(yuvReader.getSurface()));
        if (recording) outs.add(new OutputConfiguration(recorder.getSurface()));
        else outs.add(new OutputConfiguration(jpegReader.getSurface()));
        try {
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, cam::post,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            session = s; repeat();
                            if (recording && !recorderStarted) {
                                try { recorder.start(); recorderStarted = true; out.onRecording(true, withYuv ? null : "Recording without the live checks."); }
                                catch (RuntimeException e) { abortRecording("Recorder would not start: " + e.getMessage()); }
                            }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            if (recording && yuvWhileRecording) { yuvWhileRecording = false; createSession(); return; }
                            if (recording) { abortRecording("The camera could not record with these settings."); return; }
                            out.onError("Camera session failed to start.");
                        }
                    }));
        } catch (CameraAccessException | IllegalStateException e) {
            out.onError("Camera session error: " + e.getMessage());
        }
    }

    private void applyCommon(CaptureRequest.Builder b, Settings s) {
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        b.set(CaptureRequest.LENS_FOCUS_DISTANCE, Math.max(0f, Math.min(s.focusD, info.maxFocusD)));
        float zoom = Math.max(1f, Math.min(s.zoom, info.zoomMax));
        b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom);
        b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
        if (s.manualExposure && info.manualSensor) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_SENSITIVITY, s.iso);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, s.exposureNs);
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(s.exposureNs, 33_333_333L));
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, s.ev);
            b.set(CaptureRequest.CONTROL_AE_LOCK, s.aeLock);
            if (info.maxAeRegions > 0 && info.active != null) {
                // Meter the central part of what is visible (the 20D disc), not the dark room around it.
                // Region coordinates are in the un-zoomed active array, so the visible field is the centre 1/zoom.
                int w = Math.round(info.active.width() * METER_FRACTION / zoom), h = Math.round(info.active.height() * METER_FRACTION / zoom);
                int x = (info.active.width() - w) / 2, y = (info.active.height() - h) / 2;
                b.set(CaptureRequest.CONTROL_AE_REGIONS, new android.hardware.camera2.params.MeteringRectangle[]{
                        new android.hardware.camera2.params.MeteringRectangle(x, y, w, h, android.hardware.camera2.params.MeteringRectangle.METERING_WEIGHT_MAX)});
            }
        }
    }

    private void repeat() {
        if (session == null || device == null) return;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(recording ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(preview);
            if (!recording || yuvWhileRecording) b.addTarget(yuvReader.getSurface());
            if (recording) b.addTarget(recorder.getSurface());
            applyCommon(b, settings);
            session.setRepeatingRequest(b.build(), valuesCallback, cam);
        } catch (CameraAccessException | IllegalStateException | IllegalArgumentException e) {
            out.onError("Could not apply camera settings: " + e.getMessage());
        }
    }

    private final CameraCaptureSession.CaptureCallback valuesCallback = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
            long now = SystemClock.uptimeMillis();
            if (now - lastValues < 250) return;
            lastValues = now;
            out.onCameraValues(orZero(res.get(CaptureResult.LENS_FOCUS_DISTANCE)),
                    orZero(res.get(CaptureResult.SENSOR_SENSITIVITY)), orZero(res.get(CaptureResult.SENSOR_EXPOSURE_TIME)),
                    res.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
        }
    };

    private static float orZero(Float f) { return f == null ? 0 : f; }
    private static int orZero(Integer i) { return i == null ? 0 : i; }
    private static long orZero(Long l) { return l == null ? 0 : l; }

    /** Analysis thread: copy the planes, convert, run the checks, hand the result over. */
    private void onYuv(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            if (now - lastAnalysis < ANALYSIS_GAP_MS) return;
            lastAnalysis = now;
            Image.Plane[] p = img.getPlanes();
            yBuf = copy(p[0].getBuffer(), yBuf); uBuf = copy(p[1].getBuffer(), uBuf); vBuf = copy(p[2].getBuffer(), vBuf);
            int bin = info.bin, aw = img.getWidth() / bin, ah = img.getHeight() / bin;
            if (lum.length != aw * ah) { lum = new float[aw * ah]; green = new float[aw * ah]; }
            Frames.yuvToLumaGreen(yBuf, p[0].getRowStride(), uBuf, vBuf, p[1].getRowStride(), p[1].getPixelStride(),
                    img.getWidth(), img.getHeight(), bin, lum, green);
            out.onFrame(analyser.analyse(lum, green, aw, ah));
        } catch (RuntimeException e) {
            out.onError("Check failed on a frame: " + e);
        } finally {
            img.close();
        }
    }

    private static byte[] copy(ByteBuffer b, byte[] into) {
        int n = b.remaining();
        byte[] dst = into.length >= n ? into : new byte[n];
        b.get(dst, 0, n);
        return dst;
    }

    /** Takes one full-resolution JPEG with the current settings. False if busy or not ready. */
    boolean capture(Shot shot) {
        if (cam == null) return false;
        cam.post(() -> {
            if (session == null || recording || pendingShot != null) { out.onError("Camera busy. Try again."); return; }
            try {
                CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                b.addTarget(jpegReader.getSurface());
                b.addTarget(preview);
                applyCommon(b, settings);
                b.set(CaptureRequest.JPEG_ORIENTATION, relRot);
                b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
                pendingShot = shot;
                session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                    @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest rq, TotalCaptureResult res) {
                        pendingRep = new Reported(orZero(res.get(CaptureResult.LENS_FOCUS_DISTANCE)), orZero(res.get(CaptureResult.SENSOR_SENSITIVITY)),
                                orZero(res.get(CaptureResult.SENSOR_EXPOSURE_TIME)), info.jpeg.getWidth(), info.jpeg.getHeight(),
                                res.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
                        deliverStill();
                    }
                    @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest rq, CaptureFailure f) {
                        pendingShot = null; pendingJpeg = null; pendingRep = null;
                        out.onError("Capture failed (reason " + f.getReason() + ").");
                    }
                }, cam);
            } catch (CameraAccessException | IllegalStateException e) {
                pendingShot = null;
                out.onError("Capture error: " + e.getMessage());
            }
        });
        return true;
    }

    private void onJpeg(ImageReader r) {
        Image img = r.acquireNextImage();
        if (img == null) return;
        try {
            ByteBuffer b = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[b.remaining()];
            b.get(bytes);
            pendingJpeg = bytes;
        } finally {
            img.close();
        }
        deliverStill();
    }

    /** Camera thread. Fires once both the JPEG bytes and the capture result have arrived. */
    private void deliverStill() {
        if (pendingShot == null || pendingJpeg == null || pendingRep == null) return;
        out.onStill(pendingShot, pendingRep, pendingJpeg);
        pendingShot = null; pendingJpeg = null; pendingRep = null;
    }

    /** Starts video into fd (closed by this class). Recording runs until stopRecording. */
    void startRecording(ParcelFileDescriptor fd) {
        if (cam == null) return;
        cam.post(() -> {
            if (recording || device == null) return;
            try {
                MediaRecorder m = new MediaRecorder(ctx);
                m.setVideoSource(MediaRecorder.VideoSource.SURFACE);
                m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                m.setOutputFile(fd.getFileDescriptor());
                m.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
                m.setVideoSize(info.record.getWidth(), info.record.getHeight());
                m.setVideoFrameRate(30);
                m.setVideoEncodingBitRate(16_000_000);
                m.setOrientationHint(relRot);
                m.prepare();
                recorder = m; recFd = fd; recording = true; recorderStarted = false; yuvWhileRecording = true;
                createSession();
            } catch (java.io.IOException | RuntimeException e) {
                closeFd(fd);
                out.onRecording(false, "Could not start recording: " + e.getMessage());
            }
        });
    }

    void stopRecording() {
        if (cam != null) cam.post(() -> { if (recording) { finishRecording(); createSession(); } });
    }

    private void finishRecording() {
        String err = null;
        try { if (session != null) { session.stopRepeating(); session.abortCaptures(); } } catch (CameraAccessException | IllegalStateException ignored) { }
        try { if (recorderStarted) recorder.stop(); else err = "Recording never started."; }
        catch (RuntimeException e) { err = "The clip had no frames and was not saved."; }
        recorder.release();
        recorder = null; recording = false; recorderStarted = false;
        closeFd(recFd); recFd = null;
        out.onRecording(false, err);
    }

    private void abortRecording(String why) {
        if (recorder != null) recorder.release();
        recorder = null; recording = false; recorderStarted = false;
        closeFd(recFd); recFd = null;
        out.onRecording(false, why);
        createSession();
    }

    private static void closeFd(ParcelFileDescriptor fd) {
        if (fd == null) return;
        try { fd.close(); } catch (java.io.IOException ignored) { }
    }
}
