# LiveView app: analysis test results

Run 2026-12-02 04:16. Feed: liveview/test/test-feed.webm (synthetic, 360 frames), decoded by ffmpeg to full-range YUV 4:2:0 and fed through the app's own Frames.java and Analyser.java on the Mac JVM. Same four checks and thresholds as the web test (run-test.mjs). Passing says the port matches the simulation, not that it works on the physical rig.

## Web analysis size: 384 px, no binning (analysis 384 by 288)

Overall: PASS

| Check | Result | Numbers |
|---|---|---|
| Field centre error < 5% of radius (all frames, max) | PASS | max 0.42%; radius error max 1.26% |
| Optic disc within 15% of radius, low-defocus frames (60) | PASS | 60/60 within; median 6.6%, max 7.1% |
| Focus rank correlation with sharpness > 0.8 | PASS | Spearman 0.935 over 360 frames |
| Glare warning on in glare segment, off elsewhere | PASS | glare frames warned 48/48; others warned 0/308; 4 transition frames ignored |

Exposure vs truth brightness, Spearman 0.982. Speed on this Mac (JVM, not the phone): 1.68 ms per frame including the YUV conversion.

## Phone path: 640 px binned by 2 to 320 px (analysis 320 by 240)

Overall: PASS

| Check | Result | Numbers |
|---|---|---|
| Field centre error < 5% of radius (all frames, max) | PASS | max 0.52%; radius error max 1.27% |
| Optic disc within 15% of radius, low-defocus frames (60) | PASS | 60/60 within; median 5.7%, max 6.3% |
| Focus rank correlation with sharpness > 0.8 | PASS | Spearman 0.969 over 360 frames |
| Glare warning on in glare segment, off elsewhere | PASS | glare frames warned 48/48; others warned 0/308; 4 transition frames ignored |

Exposure vs truth brightness, Spearman 0.982. Speed on this Mac (JVM, not the phone): 1.23 ms per frame including the YUV conversion.

