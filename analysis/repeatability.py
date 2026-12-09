#!/usr/bin/env python3
"""Repeatability numbers from a folder of LiveView capture JSON files.

The protocol and the pass thresholds are in docs/REPEATABILITY.md. This script
only reads the JSON files the LiveView Android app saves with every photo; it
does not open the photos. Standard library only.

Folder layout: one subfolder per seating of the rig, sorted by name, each holding
the JSON files saved during that seating (copied from captures/<date>/json/):

    run-folder/
        seat-01/  LV-0001-....json  LV-0002-....json  LV-0003-....json
        seat-02/  ...
        ...
        seat-10/  ...

Run:   python3 analysis/repeatability.py run-folder
Test:  python3 -m unittest discover -s analysis
"""
import argparse
import json
import math
import statistics
import sys
from pathlib import Path

# Protocol size (docs/REPEATABILITY.md).
MIN_SEATINGS = 10
MIN_CAPTURES_PER_SEATING = 3

# Pass thresholds, fixed on 9 December 2026 before any repeatability data existed.
CENTRE_MAX_SHIFT_RADII = 0.12     # the app's own "centred" tolerance (Analyser.CENTRE_OK)
RADIUS_MAX_CV = 0.02              # about 5 mm of phone to lens distance at 250 mm
FOCUS_MIN_FRACTION_OF_BEST = 0.8  # the app's own "in focus" line (Analyser.FOCUS_READY)
GLARE_MAX_SD = 0.002              # half the app's 0.4% glare warning (Analyser.GLARE_WARN)
BRIGHTNESS_MAX_CV = 0.05          # a round number chosen in advance, not derived

# Bland and Altman (1996): two readings of the same thing differ by less than
# 2.77 x the within-subject SD for 95% of pairs (2.77 = 1.96 x sqrt 2).
RC_FACTOR = 2.77

METRICS = ("focus", "brightness", "glare", "centre_x", "centre_y", "radius")
LABELS = {
    "focus": "Sharpness (focus score)",
    "brightness": "Brightness (mean, 0 to 1)",
    "glare": "Glare (fraction of field)",
    "centre_x": "Field centre x (fraction of width)",
    "centre_y": "Field centre y (fraction of height)",
    "radius": "Field radius (fraction of width)",
}
SETTINGS = ("device", "camera id", "zoom", "focus set (D)", "exposure mode",
            "ISO set", "shutter set (s)", "pupil stop (mm)", "analysis size")


def _num(v):
    return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else None


def read_capture(data):
    """Pull the settings and metric values out of one parsed sidecar.

    Returns None for clips and for files without metrics, which the
    protocol does not use.
    """
    if str(data.get("file", "")).lower().endswith(".mp4"):
        return None
    m = data.get("metrics")
    if not isinstance(m, dict):
        return None
    cam = data.get("camera") or {}
    field = m.get("field") or {}
    found = field.get("found") is True
    values = {
        "focus": _num((m.get("focus") or {}).get("score")),
        "brightness": _num(m.get("brightness_mean")),
        "glare": _num(m.get("glare_fraction")),
        "centre_x": _num(field.get("centre_x_fraction")) if found else None,
        "centre_y": _num(field.get("centre_y_fraction")) if found else None,
        "radius": _num(field.get("radius_fraction_of_width")) if found else None,
    }
    settings = dict(zip(SETTINGS, (
        data.get("device"), cam.get("physical_camera_id"), cam.get("zoom_ratio"),
        cam.get("focus_dioptres_set"), cam.get("exposure_mode"), cam.get("iso_set"),
        cam.get("exposure_time_s_set"), data.get("stop_mm"), m.get("analysis_size"))))
    return {"file": data.get("file"), "values": values, "settings": settings,
            "field_found": found}


def load_run(folder):
    """Read every seating subfolder. Returns (seatings, notes)."""
    folder = Path(folder)
    seatings, notes = [], []
    for sub in sorted(p for p in folder.iterdir() if p.is_dir()):
        captures = []
        for f in sorted(sub.glob("*.json")):
            try:
                cap = read_capture(json.loads(f.read_text(encoding="utf-8")))
            except (OSError, ValueError) as e:
                notes.append(f"{sub.name}/{f.name}: unreadable ({e.__class__.__name__})")
                continue
            if cap is None:
                notes.append(f"{sub.name}/{f.name}: skipped (clip, or no metrics)")
                continue
            captures.append(cap)
        if captures:
            seatings.append({"name": sub.name, "captures": captures})
        else:
            notes.append(f"{sub.name}: no usable captures")
    return seatings, notes


def summarise(groups):
    """Spread of one metric. groups holds one list of readings per seating."""
    means = [statistics.fmean(g) for g in groups]
    grand = statistics.fmean(means)
    sd_between = statistics.stdev(means) if len(means) > 1 else math.nan
    ss = sum((x - mu) ** 2 for g, mu in zip(groups, means) for x in g)
    df = sum(len(g) - 1 for g in groups)
    sd_within = math.sqrt(ss / df) if df > 0 else math.nan
    return {
        "seating_means": means,
        "mean": grand,
        "sd_between": sd_between,
        "cv_between": sd_between / grand if grand else math.nan,
        "sd_within": sd_within,
        "repeatability_coefficient": RC_FACTOR * sd_within,
        "drift_per_seating": _slope(means),
    }


def _slope(ys):
    """Least squares slope of ys against 1, 2, 3, ... (drift per seating)."""
    n = len(ys)
    if n < 2:
        return math.nan
    xs = range(1, n + 1)
    mx, my = (n + 1) / 2, statistics.fmean(ys)
    return sum((x - mx) * (y - my) for x, y in zip(xs, ys)) / sum((x - mx) ** 2 for x in xs)


def _aspect(seatings):
    """Frame height / width, from the analysis size (the app runs landscape)."""
    for s in seatings:
        for c in s["captures"]:
            size = str(c["settings"].get("analysis size") or "")
            try:
                a, b = (int(v) for v in size.lower().split("x"))
                return min(a, b) / max(a, b)
            except ValueError:
                continue
    return math.nan


def centre_shifts(summary, aspect):
    """Distance of each seating's mean field centre from the mean of all seatings, in field radii."""
    xs, ys = summary["centre_x"]["seating_means"], summary["centre_y"]["seating_means"]
    mx, my = statistics.fmean(xs), statistics.fmean(ys)
    r = summary["radius"]["mean"]
    return [math.hypot((x - mx) / r, (y - my) * aspect / r) for x, y in zip(xs, ys)]


def protocol_problems(seatings):
    """Reasons the run does not meet the protocol. Empty means it does."""
    problems = []
    if len(seatings) < MIN_SEATINGS:
        problems.append(f"{len(seatings)} seatings, the protocol needs at least {MIN_SEATINGS}")
    short = [s["name"] for s in seatings if len(s["captures"]) < MIN_CAPTURES_PER_SEATING]
    if short:
        problems.append(f"fewer than {MIN_CAPTURES_PER_SEATING} captures in: {', '.join(short)}")
    caps = [c for s in seatings for c in s["captures"]]
    for key in SETTINGS:
        seen = sorted({json.dumps(c["settings"][key]) for c in caps})
        if len(seen) > 1:
            problems.append(f"{key} differs between captures: {', '.join(seen)}")
    if caps and any(c["settings"]["exposure mode"] != "manual" for c in caps):
        problems.append("exposure mode is not manual in every capture")
    if caps and any(c["settings"]["pupil stop (mm)"] is None for c in caps):
        problems.append("pupil stop tag left empty")
    return problems


# Threshold wording for the report, built from the constants above so the two cannot drift apart.
T_CENTRE = f"every seating within {CENTRE_MAX_SHIFT_RADII} field radii of the mean"
T_RADIUS = f"between-seating CV at most {RADIUS_MAX_CV:.0%}"
T_FOCUS = f"every seating at least {FOCUS_MIN_FRACTION_OF_BEST} of the best seating"
T_GLARE = f"between-seating SD at most {GLARE_MAX_SD * 100:g} percentage points"
T_BRIGHT = f"between-seating CV at most {BRIGHTNESS_MAX_CV:.0%}"


def _check(name, threshold, value, ok):
    return {"check": name, "threshold": threshold, "value": value,
            "result": "PASS" if ok else "FAIL"}


def evaluate(summary, shifts):
    """Apply the fixed pass thresholds. Missing data in any seating fails that check."""
    checks = []
    if shifts is None:
        checks.append(_check("Field centre", T_CENTRE,
                             "field missing in a seating", False))
        checks.append(_check("Field radius", T_RADIUS,
                             "field missing in a seating", False))
    else:
        worst = max(shifts)
        checks.append(_check("Field centre", T_CENTRE,
                             f"largest shift {worst:.3f} radii", worst <= CENTRE_MAX_SHIFT_RADII))
        cv = summary["radius"]["cv_between"]
        checks.append(_check("Field radius", T_RADIUS,
                             f"CV {cv * 100:.2f}%", cv <= RADIUS_MAX_CV))
    focus = summary.get("focus")
    if focus is None:
        checks.append(_check("Sharpness", T_FOCUS,
                             "focus score missing in a seating", False))
    else:
        best = max(focus["seating_means"])
        low = min(focus["seating_means"]) / best if best > 0 else math.nan
        checks.append(_check("Sharpness", T_FOCUS,
                             f"lowest seating {low:.3f} of the best", low >= FOCUS_MIN_FRACTION_OF_BEST))
    glare = summary.get("glare")
    sd = glare["sd_between"] if glare else math.nan
    checks.append(_check("Glare", T_GLARE,
                         f"SD {sd * 100:.3f} points" if glare else "glare missing in a seating",
                         bool(glare) and sd <= GLARE_MAX_SD))
    bright = summary.get("brightness")
    cv = bright["cv_between"] if bright else math.nan
    checks.append(_check("Brightness", T_BRIGHT,
                         f"CV {cv * 100:.2f}%" if bright else "brightness missing in a seating",
                         bool(bright) and cv <= BRIGHTNESS_MAX_CV))
    return checks


def analyse(folder):
    """Everything the report needs, as a dict."""
    seatings, notes = load_run(folder)
    if not seatings:
        return {"seatings": [], "notes": notes, "problems": ["no usable captures found"],
                "summary": {}, "checks": [], "verdict": "NO VERDICT"}
    for s in seatings:
        for c in s["captures"]:
            missing = [k for k in METRICS if c["values"][k] is None]
            if missing:
                notes.append(f"{s['name']}/{c['file']}: no value for {', '.join(missing)}")
    summary = {}
    for key in METRICS:
        groups = [[c["values"][key] for c in s["captures"] if c["values"][key] is not None]
                  for s in seatings]
        if all(groups):
            summary[key] = summarise(groups)
    have_field = all(k in summary for k in ("centre_x", "centre_y", "radius"))
    shifts = centre_shifts(summary, _aspect(seatings)) if have_field else None
    problems = protocol_problems(seatings)
    checks = evaluate(summary, shifts)
    if problems:
        verdict = "NO VERDICT"
    else:
        verdict = "PASS" if all(c["result"] == "PASS" for c in checks) else "FAIL"
    return {"seatings": seatings, "notes": notes, "problems": problems, "summary": summary,
            "centre_shifts": shifts, "checks": checks, "verdict": verdict}


def _fmt(v, digits=4):
    if v is None or (isinstance(v, float) and math.isnan(v)):
        return "n/a"
    return f"{0.0 if abs(v) < 1e-12 else v:.{digits}g}"  # hide float rounding noise


def report(result, folder_name):
    """Markdown report for the terminal or a results file."""
    seatings = result["seatings"]
    n_caps = sum(len(s["captures"]) for s in seatings)
    out = [f"# Repeatability report: {folder_name}", "",
           f"Seatings: {len(seatings)}. Captures used: {n_caps}. "
           f"Protocol: at least {MIN_SEATINGS} seatings, {MIN_CAPTURES_PER_SEATING} captures each.", ""]
    if result["summary"]:
        out += ["| Metric | Mean | SD between seatings | CV between seatings | SD within a seating "
                "| Repeatability coefficient (2.77 x within SD) | Drift per seating |",
                "|---|---|---|---|---|---|---|"]
        for key in METRICS:
            s = result["summary"].get(key)
            if s is None:
                out.append(f"| {LABELS[key]} | missing in at least one seating | | | | | |")
                continue
            out.append(f"| {LABELS[key]} | {_fmt(s['mean'])} | {_fmt(s['sd_between'])} | "
                       f"{_fmt(s['cv_between'] * 100, 3)}% | {_fmt(s['sd_within'])} | "
                       f"{_fmt(s['repeatability_coefficient'])} | {_fmt(s['drift_per_seating'])} |")
        out.append("")
    if result["checks"]:
        out += ["| Check | Threshold (fixed in advance) | Value | Result |", "|---|---|---|---|"]
        out += [f"| {c['check']} | {c['threshold']} | {c['value']} | {c['result']} |"
                for c in result["checks"]]
        out.append("")
    for p in result["problems"]:
        out.append(f"- Protocol not met: {p}")
    for n in result["notes"]:
        out.append(f"- Note: {n}")
    out += ["", f"Verdict: {result['verdict']}"]
    if result["verdict"] == "NO VERDICT":
        out.append("The numbers above are shown for checking, not as a repeatability result.")
    return "\n".join(out)


def main(argv=None):
    ap = argparse.ArgumentParser(description="Repeatability numbers from LiveView capture JSON files.")
    ap.add_argument("folder", help="folder with one subfolder of JSON files per seating")
    args = ap.parse_args(argv)
    folder = Path(args.folder)
    if not folder.is_dir():
        print(f"not a folder: {folder}", file=sys.stderr)
        return 2
    result = analyse(folder)
    print(report(result, folder.name))
    return 0 if result["seatings"] else 1


if __name__ == "__main__":
    sys.exit(main())
