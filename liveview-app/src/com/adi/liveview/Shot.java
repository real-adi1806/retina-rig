package com.adi.liveview;

/** One capture request: what was set and what the checks said at the moment of the tap. */
final class Shot {
    final int number;
    final String base;            // file name without extension
    final long timeMillis;
    final Settings settings;
    final Analyser.Result metrics; // may be null if no frame had been checked yet
    final int relRot;              // rotation from the analysis frame to the saved image
    final String calibration;

    Shot(int number, String base, long timeMillis, Settings settings, Analyser.Result metrics, int relRot, String calibration) {
        this.number = number; this.base = base; this.timeMillis = timeMillis; this.settings = settings;
        this.metrics = metrics; this.relRot = relRot; this.calibration = calibration;
    }
}
