"""Tests for repeatability.py on synthetic LiveView JSON files with known answers.

Run:  python3 -m unittest discover -s analysis
"""
import io
import json
import statistics
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

import repeatability as rp

HERE = Path(__file__).resolve().parent
FIRST = HERE.parent / "data" / "first-captures-2026-12-02"
WITHIN = (-1.0, 0.0, 1.0)  # three captures per seating: pooled within-seating SD is exactly 1 x step


def sidecar(focus=20.0, brightness=0.40, glare=0.010, cx=0.50, cy=0.50, radius=0.30,
            exposure="manual", zoom=5, stop=9, field=True, file="LV-0001.jpg"):
    """A JSON sidecar shaped like the one Saver.java writes for a photo."""
    return {
        "note": "Model eye bench test. Not a medical device.",
        "app": "LiveView test", "device": "Google Pixel 6 Pro", "shot": 1, "file": file,
        "saved": "2026-12-09T12:00:00Z", "stop_mm": stop,
        "camera": {"focus_dioptres_set": 5.0, "focus_distance_calibration": "approximate",
                   "zoom_ratio": zoom, "exposure_mode": exposure, "iso_set": 100,
                   "exposure_time_s_set": 0.01, "focus_dioptres_reported": 5.0, "iso": 100,
                   "exposure_time_s": 0.01, "image_width": 4032, "image_height": 3024,
                   "physical_camera_id": "2"},
        "metrics": {
            "quality": 80, "ready": True, "analysis_size": "320x240",
            "field": ({"found": True, "centre_x_fraction": cx, "centre_y_fraction": cy,
                       "radius_fraction_of_width": radius, "offset_from_centre_radii": 0.0,
                       "clipped": False, "circular": True} if field else {"found": False}),
            "focus": {"score": focus, "session_best": 30.0, "fraction_of_best": 0.7,
                      "sweep_seen": True},
            "brightness_mean": brightness, "brightness_median": brightness,
            "glare_fraction": glare, "warnings": [],
        },
    }


def write_run(root, seat_values, overrides=None):
    """seat_values: one dict of sidecar() keyword arguments per seating, used as the seating mean.
    Each seating gets three captures with focus spread by WITHIN. overrides maps
    (seat index, capture index) to extra keyword arguments."""
    overrides = overrides or {}
    for i, base in enumerate(seat_values):
        d = Path(root) / f"seat-{i + 1:02d}"
        d.mkdir(parents=True)
        for j, w in enumerate(WITHIN):
            kw = dict(base)
            kw["focus"] = kw.get("focus", 20.0) + w
            kw.update(overrides.get((i, j), {}))
            kw.setdefault("file", f"LV-{i * 3 + j + 1:04d}.jpg")
            (d / f"LV-{i * 3 + j + 1:04d}.json").write_text(json.dumps(sidecar(**kw)))


def stable_seatings(n=10):
    """Small, known seating-to-seating differences that should pass every check."""
    return [{"focus": 20.0 + 0.2 * (i % 3), "brightness": 0.40 + 0.002 * (i % 2),
             "glare": 0.010 + 0.0005 * (i % 2), "cx": 0.50 + 0.002 * (i % 2),
             "cy": 0.50, "radius": 0.30 + 0.001 * (i % 2)} for i in range(n)]


class RunCase(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name) / "run"
        self.root.mkdir()

    def tearDown(self):
        self._tmp.cleanup()

    def check(self, result, name):
        return next(c for c in result["checks"] if c["check"] == name)


class TestStatistics(RunCase):
    def test_summary_matches_hand_calculation(self):
        seats = stable_seatings()
        write_run(self.root, seats)
        s = rp.analyse(self.root)["summary"]["focus"]
        means = [x["focus"] for x in seats]
        self.assertAlmostEqual(s["mean"], statistics.fmean(means), places=9)
        self.assertAlmostEqual(s["sd_between"], statistics.stdev(means), places=9)
        self.assertAlmostEqual(s["cv_between"], statistics.stdev(means) / statistics.fmean(means), places=9)
        self.assertAlmostEqual(s["sd_within"], 1.0, places=9)
        self.assertAlmostEqual(s["repeatability_coefficient"], 2.77, places=9)

    def test_drift_is_slope_per_seating(self):
        seats = stable_seatings()
        for i, s in enumerate(seats):
            s["brightness"] = 0.40 - 0.001 * i  # LED dimming by 0.001 per seating
        write_run(self.root, seats)
        drift = rp.analyse(self.root)["summary"]["brightness"]["drift_per_seating"]
        self.assertAlmostEqual(drift, -0.001, places=9)

    def test_identical_seatings_have_zero_spread(self):
        write_run(self.root, [{"focus": 20.0}] * 10)
        s = rp.analyse(self.root)["summary"]["glare"]
        self.assertAlmostEqual(s["sd_between"], 0.0, places=12)
        self.assertAlmostEqual(s["sd_within"], 0.0, places=12)


class TestChecks(RunCase):
    def test_stable_rig_passes_every_check(self):
        write_run(self.root, stable_seatings())
        r = rp.analyse(self.root)
        self.assertEqual(r["problems"], [])
        self.assertEqual([c["result"] for c in r["checks"]], ["PASS"] * 5)
        self.assertEqual(r["verdict"], "PASS")

    def test_one_seating_shifted_sideways_fails_centre(self):
        seats = stable_seatings()
        for s in seats:
            s["cx"], s["radius"] = 0.50, 0.30
        seats[4]["cx"] = 0.50 + 0.2 * 0.30  # 0.2 field radii to the right
        write_run(self.root, seats)
        r = rp.analyse(self.root)
        # The mean moves by a tenth of the shift, so that seating sits 0.18 radii from it.
        self.assertAlmostEqual(max(r["centre_shifts"]), 0.18, places=6)
        self.assertEqual(self.check(r, "Field centre")["result"], "FAIL")
        self.assertEqual(r["verdict"], "FAIL")

    def test_vertical_shift_is_scaled_by_frame_aspect(self):
        seats = [{"focus": 20.0} for _ in range(10)]
        # 0.1 of frame height = 24 px of 240; radius 0.3 of width = 96 px of 320; 24 / 96 = 0.25 radii.
        seats[0]["cy"] = 0.60
        write_run(self.root, seats)
        r = rp.analyse(self.root)
        self.assertAlmostEqual(r["centre_shifts"][0], 0.9 * 0.25, places=6)

    def test_radius_spread_over_two_percent_fails(self):
        seats = stable_seatings()
        for i, s in enumerate(seats):
            s["radius"] = 0.30 * (1.03 if i % 2 else 0.97)  # CV about 3.2%
        write_run(self.root, seats)
        r = rp.analyse(self.root)
        self.assertGreater(r["summary"]["radius"]["cv_between"], 0.02)
        self.assertEqual(self.check(r, "Field radius")["result"], "FAIL")

    def test_one_soft_seating_fails_sharpness(self):
        seats = stable_seatings()
        seats[7]["focus"] = 0.7 * 20.4  # below 0.8 of the best seating
        write_run(self.root, seats)
        r = rp.analyse(self.root)
        self.assertEqual(self.check(r, "Sharpness")["result"], "FAIL")
        self.assertEqual(self.check(r, "Glare")["result"], "PASS")

    def test_glare_spread_fails_above_threshold(self):
        seats = stable_seatings()
        for i, s in enumerate(seats):
            s["glare"] = 0.010 if i % 2 else 0.016  # SD about 0.32 percentage points
        write_run(self.root, seats)
        r = rp.analyse(self.root)
        self.assertGreater(r["summary"]["glare"]["sd_between"], rp.GLARE_MAX_SD)
        self.assertEqual(self.check(r, "Glare")["result"], "FAIL")

    def test_brightness_spread_fails_above_threshold(self):
        seats = stable_seatings()
        for i, s in enumerate(seats):
            s["brightness"] = 0.40 if i % 2 else 0.46
        write_run(self.root, seats)
        self.assertEqual(self.check(rp.analyse(self.root), "Brightness")["result"], "FAIL")

    def test_lost_field_in_a_whole_seating_fails_centre(self):
        overrides = {(3, j): {"field": False} for j in range(3)}
        write_run(self.root, stable_seatings(), overrides)
        r = rp.analyse(self.root)
        self.assertIsNone(r["centre_shifts"])
        self.assertEqual(self.check(r, "Field centre")["result"], "FAIL")
        self.assertEqual(r["verdict"], "FAIL")


class TestProtocol(RunCase):
    def test_too_few_seatings_gives_no_verdict(self):
        write_run(self.root, stable_seatings(4))
        r = rp.analyse(self.root)
        self.assertEqual(r["verdict"], "NO VERDICT")
        self.assertTrue(any("4 seatings" in p for p in r["problems"]))
        self.assertIn("focus", r["summary"])  # numbers still shown for checking

    def test_auto_exposure_gives_no_verdict(self):
        overrides = {(0, 0): {"exposure": "auto"}}
        write_run(self.root, stable_seatings(), overrides)
        r = rp.analyse(self.root)
        self.assertEqual(r["verdict"], "NO VERDICT")
        self.assertTrue(any("exposure mode" in p for p in r["problems"]))

    def test_changed_zoom_is_flagged(self):
        overrides = {(5, 1): {"zoom": 4}}
        write_run(self.root, stable_seatings(), overrides)
        r = rp.analyse(self.root)
        self.assertTrue(any(p.startswith("zoom differs") for p in r["problems"]))

    def test_empty_stop_tag_is_flagged(self):
        write_run(self.root, [dict(s, stop=None) for s in stable_seatings()])
        r = rp.analyse(self.root)
        self.assertTrue(any("pupil stop tag" in p for p in r["problems"]))

    def test_clips_and_broken_files_are_skipped_with_a_note(self):
        write_run(self.root, stable_seatings())
        seat = self.root / "seat-01"
        (seat / "clip.json").write_text(json.dumps(sidecar(file="LV-0099.mp4")))
        (seat / "broken.json").write_text("{not json")
        r = rp.analyse(self.root)
        self.assertEqual(len(r["seatings"][0]["captures"]), 3)
        self.assertEqual(len(r["notes"]), 2)
        self.assertEqual(r["verdict"], "PASS")


class TestFirstCaptureFiles(unittest.TestCase):
    """The two real sidecars from 2 December 2026 parse into the expected fields."""

    def test_photo_sidecar_values(self):
        data = json.loads((FIRST / "LV-0001-20261202-041413.json").read_text())
        cap = rp.read_capture(data)
        self.assertEqual(cap["values"]["focus"], 5.6)
        self.assertEqual(cap["values"]["glare"], 0.01891)
        self.assertEqual(cap["values"]["radius"], 0.3198)
        self.assertEqual(cap["settings"]["exposure mode"], "auto")
        self.assertIsNone(cap["settings"]["pupil stop (mm)"])

    def test_clip_sidecar_is_skipped(self):
        data = json.loads((FIRST / "LV-0002-20261202-041542.json").read_text())
        self.assertIsNone(rp.read_capture(data))


class TestCommandLine(RunCase):
    def test_report_prints_tables_and_verdict(self):
        write_run(self.root, stable_seatings())
        buf = io.StringIO()
        with redirect_stdout(buf):
            code = rp.main([str(self.root)])
        text = buf.getvalue()
        self.assertEqual(code, 0)
        self.assertIn("| Sharpness (focus score) |", text)
        self.assertIn("Verdict: PASS", text)
        self.assertNotIn(str(self.root.parent), text)  # folder name only, no full path

    def test_folder_with_no_captures_exits_1(self):
        buf = io.StringIO()
        with redirect_stdout(buf):
            code = rp.main([str(self.root)])
        self.assertEqual(code, 1)
        self.assertIn("NO VERDICT", buf.getvalue())

    def test_missing_folder_exits_2(self):
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            self.assertEqual(rp.main([str(self.root / "nope")]), 2)


if __name__ == "__main__":
    unittest.main()
