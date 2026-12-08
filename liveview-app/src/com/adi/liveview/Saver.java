package com.adi.liveview;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Writes captures to shared storage, where adb can pull them over USB.
 * JPEG: Pictures/LiveView. Video: Movies/LiveView. JSON sidecars: Documents/LiveView
 * (Android only lets an app put non-media files in Documents or Download).
 */
final class Saver {
    static final String PICTURES = "Pictures/LiveView/", MOVIES = "Movies/LiveView/", DOCUMENTS = "Documents/LiveView/";
    static final String NOTE = "Model eye bench test. Not a medical device.";

    private Saver() {}

    static Uri insert(ContentResolver cr, Uri collection, String dir, String name, String mime, boolean pending) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir);
        if (pending) v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        return cr.insert(collection, v);
    }

    static void write(ContentResolver cr, Uri uri, byte[] bytes) throws IOException {
        try (OutputStream o = cr.openOutputStream(uri)) {
            if (o == null) throw new IOException("no output stream for " + uri);
            o.write(bytes);
        }
    }

    static void saveJpeg(Context c, String base, byte[] jpeg) throws IOException {
        ContentResolver cr = c.getContentResolver();
        Uri u = insert(cr, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), PICTURES, base + ".jpg", "image/jpeg", false);
        if (u == null) throw new IOException("MediaStore refused the photo");
        write(cr, u, jpeg);
    }

    static void saveJson(Context c, String base, JSONObject json) throws IOException, JSONException {
        ContentResolver cr = c.getContentResolver();
        Uri u = insert(cr, MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), DOCUMENTS, base + ".json", "application/json", false);
        if (u == null) throw new IOException("MediaStore refused the JSON file");
        write(cr, u, json.toString(2).getBytes(StandardCharsets.UTF_8));
    }

    /** A pending video entry; call finishVideo when the recorder has stopped. */
    static Uri newVideo(Context c, String base) {
        return insert(c.getContentResolver(), MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), MOVIES, base + ".mp4", "video/mp4", true);
    }

    static ParcelFileDescriptor openForWrite(Context c, Uri u) throws IOException {
        ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(u, "rw");
        if (fd == null) throw new IOException("could not open " + u);
        return fd;
    }

    static void finishVideo(Context c, Uri u, boolean keep) {
        ContentResolver cr = c.getContentResolver();
        if (!keep) { cr.delete(u, null, null); return; }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(u, v, null, null);
    }

    static String stamp(long t) {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.UK).format(new Date(t));
    }

    static String iso(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.UK);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new Date(t));
    }

    /** The JSON sidecar for a still or a clip. rep may be null (clips). */
    static JSONObject sidecar(Shot s, CameraController.Reported rep, String file, String appVersion) throws JSONException {
        JSONObject j = new JSONObject();
        j.put("note", NOTE);
        j.put("app", "LiveView " + appVersion);
        j.put("device", Build.MANUFACTURER + " " + Build.MODEL);
        j.put("shot", s.number);
        j.put("file", file);
        j.put("saved", iso(s.timeMillis));
        j.put("stop_mm", s.settings.stopMm == null ? JSONObject.NULL : s.settings.stopMm);
        JSONObject cam = new JSONObject();
        cam.put("focus_dioptres_set", round(s.settings.focusD, 3));
        cam.put("focus_distance_calibration", s.calibration);
        cam.put("zoom_ratio", round(s.settings.zoom, 2));
        cam.put("exposure_mode", s.settings.manualExposure ? "manual" : "auto");
        if (s.settings.manualExposure) {
            cam.put("iso_set", s.settings.iso);
            cam.put("exposure_time_s_set", s.settings.exposureNs / 1e9);
        } else {
            cam.put("ev_steps", s.settings.ev);
            cam.put("ae_locked", s.settings.aeLock);
        }
        if (rep != null) {
            cam.put("focus_dioptres_reported", round(rep.focusD, 3));
            cam.put("iso", rep.iso);
            cam.put("exposure_time_s", rep.exposureNs / 1e9);
            cam.put("image_width", rep.width);
            cam.put("image_height", rep.height);
            cam.put("physical_camera_id", rep.physicalId == null ? JSONObject.NULL : rep.physicalId);
        }
        j.put("camera", cam);
        j.put("metrics", s.metrics == null ? JSONObject.NULL : metrics(s.metrics, s.relRot));
        return j;
    }

    private static JSONObject metrics(Analyser.Result r, int rot) throws JSONException {
        JSONObject m = new JSONObject();
        m.put("quality", r.quality);
        m.put("ready", r.ready);
        m.put("analysis_size", r.w + "x" + r.h);
        JSONObject f = new JSONObject();
        f.put("found", r.fieldFound);
        if (r.fieldFound) {
            float[] p = new float[2];
            OverlayView.toDisplay(rot, r.w, r.h, r.cx, r.cy, p);
            boolean sideways = rot == 90 || rot == 270;
            f.put("centre_x_fraction", round(p[0], 4));
            f.put("centre_y_fraction", round(p[1], 4));
            f.put("radius_fraction_of_width", round(r.r / (sideways ? r.h : r.w), 4));
            f.put("offset_from_centre_radii", round(r.offDist, 3));
            f.put("clipped", r.clipped);
            f.put("circular", r.circular);
        }
        m.put("field", f);
        if (!Float.isNaN(r.focusRaw)) {
            JSONObject fo = new JSONObject();
            fo.put("score", round(r.focusRaw, 2));
            fo.put("session_best", round(r.focusBest, 2));
            fo.put("fraction_of_best", round(r.focusRel, 3));
            fo.put("sweep_seen", r.sweepSeen);
            m.put("focus", fo);
        }
        if (!Float.isNaN(r.exposureMean)) {
            m.put("brightness_mean", round(r.exposureMean, 4));
            m.put("brightness_median", round(r.exposureMedian, 4));
            m.put("glare_fraction", round(r.glareFraction, 5));
        }
        m.put("warnings", new JSONArray(r.warnings));
        return m;
    }

    private static double round(double v, int places) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 0;
        double k = Math.pow(10, places);
        return Math.round(v * k) / k;
    }
}
