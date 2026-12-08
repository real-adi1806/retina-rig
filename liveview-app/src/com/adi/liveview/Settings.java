package com.adi.liveview;

import android.content.SharedPreferences;

/** Camera settings the user controls. Immutable: every change makes a new copy. */
final class Settings {
    final float focusD;          // dioptres asked of the lens
    final float zoom;            // zoom ratio (1 = main camera's full field)
    final boolean manualExposure;
    final int ev;                // AE compensation steps (auto mode)
    final boolean aeLock;
    final int iso;               // manual mode
    final long exposureNs;       // manual mode
    final Integer stopMm;        // pupil stop in the rig, null if not set

    Settings(float focusD, float zoom, boolean manualExposure, int ev, boolean aeLock, int iso, long exposureNs, Integer stopMm) {
        this.focusD = focusD; this.zoom = zoom; this.manualExposure = manualExposure; this.ev = ev; this.aeLock = aeLock;
        this.iso = iso; this.exposureNs = exposureNs; this.stopMm = stopMm;
    }

    /** Rig defaults: focus where the eye's image was sharp on 2 Dec, zoom so the 20D fills most of the frame. */
    static Settings defaults() { return new Settings(6.55f, 3f, false, 0, false, 400, 16_666_667L, null); }

    Settings withFocus(float d) { return new Settings(d, zoom, manualExposure, ev, aeLock, iso, exposureNs, stopMm); }
    Settings withZoom(float z) { return new Settings(focusD, z, manualExposure, ev, aeLock, iso, exposureNs, stopMm); }
    Settings withManual(boolean m) { return new Settings(focusD, zoom, m, ev, aeLock, iso, exposureNs, stopMm); }
    Settings withEv(int e) { return new Settings(focusD, zoom, manualExposure, e, aeLock, iso, exposureNs, stopMm); }
    Settings withAeLock(boolean l) { return new Settings(focusD, zoom, manualExposure, ev, l, iso, exposureNs, stopMm); }
    Settings withIso(int i) { return new Settings(focusD, zoom, manualExposure, ev, aeLock, i, exposureNs, stopMm); }
    Settings withExposure(long ns) { return new Settings(focusD, zoom, manualExposure, ev, aeLock, iso, ns, stopMm); }
    Settings withStop(Integer s) { return new Settings(focusD, zoom, manualExposure, ev, aeLock, iso, exposureNs, s); }

    static Settings load(SharedPreferences p) {
        Settings d = defaults();
        int stop = p.getInt("stop", -1);
        return new Settings(p.getFloat("focusD", d.focusD), p.getFloat("zoom", d.zoom), p.getBoolean("manual", d.manualExposure),
                p.getInt("ev", d.ev), false, p.getInt("iso", d.iso), p.getLong("expNs", d.exposureNs), stop < 0 ? null : stop);
    }

    void save(SharedPreferences p) {
        p.edit().putFloat("focusD", focusD).putFloat("zoom", zoom).putBoolean("manual", manualExposure).putInt("ev", ev)
                .putInt("iso", iso).putLong("expNs", exposureNs).putInt("stop", stopMm == null ? -1 : stopMm).apply();
    }
}
