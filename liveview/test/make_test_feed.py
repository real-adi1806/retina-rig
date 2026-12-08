"""Render the simulated bench-rig feed and its per-frame ground truth.

Reuses synthetic_fundus() from ../../retfound-degradation/demo_optics_degrade.py (read only).
The fundus sits inside a bright circular field on black, then the whole frame is flipped 180
degrees, as an indirect image from the rig would be. Ground truth is written in UPRIGHT
coordinates (what the app reports with "Flip 180" on) and in raw coordinates.

Sweeps over the clip (u = time / duration):
  defocus   Gaussian blur sigma 6 px -> 0 -> 6 px (sharpest at u = 0.5)
  drift     the field centre wanders slowly
  dim       gain falls to 0.35 for u in [0.13, 0.27] (smooth edges)
  glare     two bright reflections, on for u in [0.60, 0.74] (hard on and off)

Run:  retfound-degradation/.venv/bin/python make_test_feed.py
"""
import json, subprocess, sys
from pathlib import Path
import numpy as np
from scipy import ndimage as ndi

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / "retfound-degradation"))
import demo_optics_degrade as demo  # noqa: E402  (read only use)

W, H, FPS, SECONDS = 640, 480, 15, 24
R = 170.0                      # field radius in the video, pixels
NF = FPS * SECONDS
SIGMA_MAX = 6.0
DIM = (0.13, 0.27, 0.35)       # start, end, gain
GLARE = (0.60, 0.74)
SEED = 7


def smooth(u, a, b, edge=0.025):
    """1 inside [a, b], easing to 0 over `edge` at each side."""
    up = np.clip((u - (a - edge)) / edge, 0, 1)
    down = np.clip(((b + edge) - u) / edge, 0, 1)
    s = np.minimum(up, down)
    return s * s * (3 - 2 * s)


def main():
    fundus = demo.synthetic_fundus()                      # 512 x 512 x 3, float32
    fs = fundus.shape[0]
    fc = (fs - 1) / 2.0
    fr = 0.46 * fs                                        # fundus field radius
    scale = R / fr
    # pre-smooth lightly so shrinking by 0.72 does not alias
    fundus = np.stack([ndi.gaussian_filter(fundus[..., c], 0.5) for c in range(3)], -1)
    yy, xx = np.mgrid[:H, :W].astype(np.float32)
    rng = np.random.default_rng(SEED)

    procs = []
    for name, args in (("test-feed.mp4", ["-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "14", "-movflags", "+faststart"]),
                       ("test-feed.webm", ["-c:v", "libvpx-vp9", "-pix_fmt", "yuv420p", "-crf", "20", "-b:v", "0"])):
        cmd = ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}",
               "-r", str(FPS), "-i", "-", *args, str(HERE / name)]
        procs.append(subprocess.Popen(cmd, stdin=subprocess.PIPE))

    truth = []
    for i in range(NF):
        u = i / (NF - 1)
        sigma = SIGMA_MAX * abs(2 * u - 1)
        cx = W / 2 + 70 * np.sin(2 * np.pi * 0.8 * u + 0.3)
        cy = H / 2 + 38 * np.sin(2 * np.pi * 0.5 * u + 1.0)
        gain = 1.0 - (1.0 - DIM[2]) * smooth(u, DIM[0], DIM[1])
        glare_on = GLARE[0] <= u <= GLARE[1]

        # map output pixels to fundus pixels (bilinear), black outside the fundus
        sy = (yy - cy) / scale + fc
        sx = (xx - cx) / scale + fc
        frame = np.stack([ndi.map_coordinates(fundus[..., c], [sy, sx], order=1, cval=0.0) for c in range(3)], -1)
        frame *= gain
        if sigma > 0.05:
            frame = np.stack([ndi.gaussian_filter(frame[..., c], sigma) for c in range(3)], -1)
        if glare_on:
            add = np.zeros((H, W), np.float32)
            for (gx, gy, rad) in ((-0.35, -0.25, 0.11), (0.22, 0.46, 0.07)):
                d = np.hypot(xx - (cx + gx * R), yy - (cy + gy * R))
                core = np.minimum(1.0, 2.0 * np.exp(-(d / (rad * R)) ** 6))
                halo = 0.22 * np.exp(-0.5 * (d / (0.30 * R)) ** 2)
                add += core + halo
            frame = frame + add[..., None]
        frame = np.clip(frame + rng.normal(0, 0.006, frame.shape).astype(np.float32), 0, 1)

        # ground truth: brightness is measured on the final frame inside 0.9 of the true radius
        d_c = np.hypot(xx - cx, yy - cy)
        inner = d_c <= 0.9 * R
        luma = frame @ np.array([0.299, 0.587, 0.114], np.float32)
        disc_up = (cx + 0.40 * R, cy - 0.03 * R)
        truth.append({
            "frame": i, "t": round(i / FPS, 4), "u": round(u, 5),
            "field_upright": {"cx": float(cx), "cy": float(cy), "r": R},
            "field_raw": {"cx": float(W - 1 - cx), "cy": float(H - 1 - cy), "r": R},
            "disc_upright": {"x": float(disc_up[0]), "y": float(disc_up[1])},
            "disc_raw": {"x": float(W - 1 - disc_up[0]), "y": float(H - 1 - disc_up[1])},
            "defocus_sigma": float(sigma), "sharpness": float(-sigma),
            "glare": bool(glare_on), "gain": float(gain),
            "brightness": float(luma[inner].mean()),
        })
        rgb = (np.rot90(frame, 2) * 255 + 0.5).astype(np.uint8)   # flip 180: the raw feed
        raw = np.ascontiguousarray(rgb).tobytes()
        for p in procs:
            p.stdin.write(raw)
    for p in procs:
        p.stdin.close()
    for p in procs:
        if p.wait() != 0:
            raise SystemExit("ffmpeg failed")
    meta = {"width": W, "height": H, "fps": FPS, "frames": NF, "field_radius": R, "sigma_max": SIGMA_MAX,
            "dim": {"u0": DIM[0], "u1": DIM[1], "gain": DIM[2]}, "glare": {"u0": GLARE[0], "u1": GLARE[1]},
            "note": "upright coordinates are those of the image after Flip 180; raw are as stored in the video"}
    (HERE / "ground-truth.json").write_text(json.dumps({"meta": meta, "frames": truth}))
    print("wrote", NF, "frames")


if __name__ == "__main__":
    main()
