# Live view test results

Run: 2026-11-22T11:49:09.533Z. Feed: test/test-feed.webm (360 frames, 640 by 480, 15 fps), loaded as a file. Browser: headless Chromium via Playwright. Coordinates compared in upright orientation (Flip 180 on, the default).

Overall: PASS

| Check | Result | Numbers |
|---|---|---|
| Field centre error < 5% of radius (all frames, max) | PASS | max 0.36%, mean 0.24%, 95th pct 0.28%; radius error max 1.27% |
| Optic disc within 15% of radius, low-defocus frames (sigma <= 1 px, 60 frames) | PASS | 60/60 within tolerance (100.0%); median error 6.6%, max 7.2% of radius; glare frames 0/0, non-glare 60/60 |
| Focus rank correlation with sharpness > 0.8 (all frames) | PASS | Spearman 0.921 over 360 frames (0.971 over 243 frames with no glare and no dimming); focus peak at frame 188, sharpest frame 179 |
| Glare warning on in glare segment, off elsewhere | PASS | glare frames warned 48/48; non-glare frames warned 0/308; 4 transition frames ignored |

## Other measurements

- Exposure vs ground-truth brightness, Spearman: 0.979.
- Disc error over all 360 frames (including strongly blurred): median 6.9% of radius; found on 360 frames.
- Disc during the glare segment (blur sigma 1.2 to 2.9 px, so outside the gated check): 50/50 within 15% of radius, median error 10.2%, max 10.8%.
- Speed in headless Chromium on this Mac, playing the clip: 120 fps, analysis 2.4 ms per frame (the display loop runs at the browser frame rate). Analysis plus drawing repeated on one frame: 2.7 ms per frame. This is not a measurement with a live camera.
- Page errors: none.

## Method

- ground-truth.json holds, per frame: field centre and radius, disc centre, blur sigma, glare flag, gain and measured brightness.
- The page is driven by seeking the paused video to each frame centre and calling window.liveview.analyseNow().
- Screenshots: screenshot-sharp.png (frame 179, vessel overlay on), screenshot-blurred-arrow.png (frame 354), screenshot-glare.png (frame 224).
- Disc check uses sigma <= 1 px as "low defocus". The simulated feed is synthetic: passing here says the code works on this simulation, not that it will on the physical rig.
