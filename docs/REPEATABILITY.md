# Repeatability protocol

Status: **not run.** No repeatability data exists yet. The pass thresholds below were fixed on 9 December 2026, before any data. If one is changed after data is collected, the old value stays here next to the new one, with the reason.

Model eye only. [SAFETY.md](../SAFETY.md) applies to every step.

## The question

If the rig is taken apart and put back together, does the same photo come back? Here "the same" means: the field circle lands in the same place at the same size, and the sharpness, brightness and glare readings stay inside limits set in advance.

## Before you start

1. **Focus the model eye.** Slide the retina sleeve until the retina image is sharpest near the designed 5.0 D in the LiveView app (on 2 December 2026 it was at about 6.55 D). Mark the sleeve with a pen line. It does not move again during the test.
2. **Lock the camera.** Zoom 3x or more, manual focus in dioptres, manual ISO and shutter. Pick ISO and shutter so the brightness reading sits inside the app's OK band (0.25 to 0.65). Manual exposure has not been tried in the rig yet, so check that it holds before you start. Auto exposure would hide brightness changes, so the script refuses to give a verdict without manual exposure.
3. **Tag the pupil stop** (9 mm) in the app. The first captures left this tag empty; the script refuses to give a verdict without it.
4. **Fix the rails.** Rails A and B stay joined and taped to the bench for the whole test.
5. **Mark the positions.** Put a strip of tape on the rail beside the cradle and each carriage and draw a fine pen line at each part's front edge. Measure the two distances with a ruler (phone glass to 20D centre, about 250 mm; 20D centre to pupil stop, about 62.5 mm) and write them in the log.
6. **Measure the LED current** (voltage across the resistor divided by its resistance) and write it in the log.
7. **Same room every time:** dimmed, phone torch off, LED on.

## The run

10 seatings and 30 captures. Seating 1 is the set-up above. Seatings 2 to 10 each follow one full remove-and-reseat cycle, so there are 9 cycles.

One cycle:

1. Pull all three wedge keys.
2. Slide the phone out of the cradle (leave the app open and the screen on). Lift the cradle, the lens carriage and the eye carriage off the rail. Take the lens cap off and lift the 20D off its saddle.
3. Rebuild: the 20D back on the saddle's smooth band, cap on, the cradle and carriages back on the rail with their front edges on the pen lines, keys pushed in until they lock, the phone back in the cradle (main camera over the 8 mm hole, button edge up).
4. Do not touch the app's settings, the retina sleeve or the pupil stop.

In every seating, once the field circle on screen has stopped moving, press Capture three times, about 5 seconds apart, without touching the rig.

After seating 10, measure the LED current again and write it in the log. A log row per seating holds: seating number, time, the three file names, and anything that needed a second push or a wrap of tape.

## Run the analysis

```
liveview-app/pull.sh                                  # photos and JSON into captures/<date>/
mkdir -p repeat-run/seat-01                           # one folder per seating, seat-01 to seat-10
cp captures/<date>/json/LV-0001-*.json captures/<date>/json/LV-0002-*.json captures/<date>/json/LV-0003-*.json repeat-run/seat-01/
#  ... and so on for each seating, using the file names in the log
python3 analysis/repeatability.py repeat-run
```

The script reads only the JSON files, never the photos. It skips clips, checks that every capture used the same device, camera, zoom, focus, exposure mode, ISO, shutter, pupil stop and analysis size, prints a table per metric and a PASS or FAIL per check, then an overall verdict. If the protocol was not followed it still prints the numbers but gives no verdict. Its tests run on synthetic JSON files with known answers:

```
python3 -m unittest discover -s analysis
```

When results are reported, the 30 JSON files and the log go into this repository with them, so anyone can rerun the numbers.

## What is compared

Every metric is one the app already writes into each capture's JSON file. The app measures them on the 320 by 240 preview frame at the moment of the tap, not on the saved photo.

| Metric | JSON field | What it is |
|---|---|---|
| Sharpness | `metrics.focus.score` | Variance of the Laplacian of the green channel inside the inner 90% of the field circle, divided by the mean green level squared, times 1000. The raw score is used, not `fraction_of_best`, because that fraction depends on the sharpest frame of the session. |
| Brightness | `metrics.brightness_mean` | Mean luma inside the inner 90% of the field circle, 0 to 1. |
| Glare | `metrics.glare_fraction` | Share of pixels inside the inner 90% of the field circle with a green value of 245 out of 255 or more (clipped highlights). |
| Field centre | `metrics.field.centre_x_fraction`, `centre_y_fraction` | Centre of the bright circle, as fractions of the frame's width and height. |
| Field radius | `metrics.field.radius_fraction_of_width` | Radius of the bright circle, as a fraction of the frame's width. |

For each metric the script reports:

- **Between-seating SD and CV** (SD divided by the mean) of the 10 seating means, where each seating mean averages its 3 captures. This is how much a reseat moves the reading.
- **Within-seating SD**, pooled over all seatings. This is the noise floor when nothing is touched.
- **Repeatability coefficient**, 2.77 x the within-seating SD (Bland and Altman 1996). Two captures taken without touching the rig differ by less than this in 95% of pairs.
- **Drift**, the least-squares slope of the seating means against seating number. A steady fall in brightness points at the cells rather than the fit.
- **Field centre shift**, the distance of each seating's mean centre from the mean of all seatings, in field radii. Vertical shifts are scaled by the frame's height to width ratio (the app runs in landscape).

Bland-Altman limits of agreement compare two methods, or two readings, across many subjects. This test has one model eye measured many times, so the spread between and within seatings is the useful summary instead.

Why 10 seatings: with 10 values, the 95% confidence interval for a standard deviation runs from about 0.69 to 1.83 times the estimate (from the chi-square distribution with 9 degrees of freedom: the square roots of 9 / 19.02 and 9 / 2.70). With 5 seatings it would run from about 0.60 to 2.87 times, too wide to hold against a threshold.

## Pass thresholds (fixed 9 December 2026, before any data)

| Check | Passes if | Why this number |
|---|---|---|
| Field centre | every seating's mean centre is within 0.12 field radii of the mean of all seatings | 0.12 radii is the app's own "centred" tolerance (`CENTRE_OK` in `Analyser.java`, `centreOk` in `analyse.js`). A reseat inside it does not change what the app tells you to do. |
| Field radius | between-seating CV is at most 2% | The field circle is the 20D seen from the phone, so at fixed zoom its radius goes roughly as 1 / (phone to lens distance). 2% is about 5 mm at 250 mm. |
| Sharpness | every seating's mean focus score is at least 0.8 of the best seating's | The app counts a frame as in focus at 0.8 of the session best (`FOCUS_READY`). A reseat below that would send you back to refocus. |
| Glare | between-seating SD is at most 0.2 percentage points of the field | Half the app's 0.4% glare warning (`GLARE_WARN`), so two SDs of reseat spread stay inside the warning line. |
| Brightness | between-seating CV is at most 5% | A round number chosen now, not derived. Brightness moves with where the LED's image lands in the pupil stop and with the cells; more than 5% from reseating alone would need its own explanation. |

The verdict is PASS only if all five checks pass and the protocol was followed: at least 10 seatings, at least 3 captures in each, identical camera settings in every capture, manual exposure, and the pupil stop tagged. The within-seating SD and the drift have no threshold; they are there to explain a failure.

## What this test does not cover

- A second print of the parts, a second phone or a second 20D.
- Separating the two rails.
- Refocusing after each reseat. Focus stays locked, so the test asks whether the image comes back, not whether a person finds the same focus again.
- The 7, 5 and 3 mm pupil stops, and the crossed-polariser glare test.
- Light output. See [SAFETY.md](../SAFETY.md).

## Reference

- Bland JM, Altman DG. Statistics notes: measurement error. *BMJ* 1996;313:744.
