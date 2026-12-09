# retina-rig

A 3D-printed bench that holds a phone, a 20D condensing lens and a model eye on one rail, so that photos of a model retina can, in principle, be repeated with one thing changed at a time. 16 print files, 19 parts, no screws. It is a build log for one prototype; [Status](#status-9-december-2026) lists what works, what does not yet, and what has not been measured.

[![tests](https://github.com/real-adi1806/retina-rig/actions/workflows/tests.yml/badge.svg)](https://github.com/real-adi1806/retina-rig/actions/workflows/tests.yml) [![licence: CC BY-NC 4.0](https://img.shields.io/badge/licence-CC%20BY--NC%204.0-lightgrey.svg)](LICENSE)

> **Model eye only.** Nobody's eye goes behind this rig, yours included. Its light output has never been measured, and the 20D lens focuses the LED's light into the pupil. Read [SAFETY.md](SAFETY.md) before you build it. Not a medical device.

![CAD render of the rig, numbered: 1 phone, 2 phone cradle, 3 LED film cap, 4 and 5 rails, 6 carriage base, 7 wedge key, 8 lens post and saddle, 9 lens cap, 10 20D lens, 11 eye post, 12 eye barrel, 14 retina sleeve](images/rig-render.png)

CAD render, not a photo. 1 phone, 2 phone cradle, 3 LED film cap, 4 rail A, 5 rail B, 6 carriage base, 7 wedge key, 8 lens post and saddle, 9 lens cap, 10 20D lens, 11 eye post, 12 eye barrel, 14 retina sleeve. Part 13 (the macro lens) and the pupil stops are hidden inside the barrel. The render leaves out the second carriage base: on the real rig the eye post stands in its own carriage base, the same way the lens post does.

## Status, 9 December 2026

- **Designed and printed:** yes. The prototype was printed and assembled on its rail (steps 1 to 7 of [Assemble](#assemble)) by 2 December 2026.
- **First model-eye captures:** yes. One photo and one 10 second clip on 2 December 2026, with the 9 mm pupil stop. Both are out of focus and show glare ([First captures](#first-captures-2-december-2026)).
- **Focus:** the lens distance matches. The 20D rim was sharpest at 4.00 D, which is 250 mm, the design distance. The model eye itself needs adjusting: its retina image was sharpest at about 6.55 D instead of the designed 5.0 D, so the printed target sits too close to the eye's lens. Sliding the retina sleeve outwards should fix this. It has not been done yet.
- **Glare:** present. The app found clipped highlights on 1.9% of the field in the photo and on 4.6% when the clip started; it warns above 0.4%. Where each reflection comes from has not been traced. Planned fix: tilt the 20D a few degrees, then run the crossed-polariser test ([Glare test](#glare-test-crossed-polarisers)). No results yet.
- **Repeatability:** not measured. The protocol and its pass thresholds were written down before any data exists: 10 seatings (9 full remove-and-reseat cycles), 3 captures in each with the camera settings locked, and the spread between seatings compared with the spread within a seating ([docs/REPEATABILITY.md](docs/REPEATABILITY.md)). [`analysis/repeatability.py`](analysis/repeatability.py) computes the numbers from the app's JSON files.
- **Light output:** not measured. Model eye only ([SAFETY.md](SAFETY.md)).

## Quick start

1. Print the 16 files in [`stl/`](stl) ([Print](#print)).
2. Buy the parts in [Parts](#parts) and wire the LED ([Wire](#wire)). Check the current with a meter before first use.
3. Assemble ([Assemble](#assemble)), then point the phone at the model eye with the LiveView app ([Use](#use)).

The scripts assume macOS, Homebrew JDK 17 (`/opt/homebrew/opt/openjdk@17`) and the default Android SDK path (`~/Library/Android/sdk`, platform 34, build-tools 34.0.0). `liveview-app/test/run-test.sh` also needs `ffmpeg` and `python3`. `liveview-app/build.sh` signs the app with a key you supply: set `RIG_KEYSTORE` (path) and `RIG_KEYSTORE_PASS` (password) first; a comment at the top of the script's signing section gives the `keytool` command to make a throwaway one.

Browser live view test: run `npm install playwright-core` and `npx playwright-core install chromium-headless-shell`, then `node liveview/test/run-test.mjs`. It writes `liveview/test/RESULTS.md` and three screenshots.

Repeatability analysis test: `python3 -m unittest discover -s analysis` (Python 3, standard library only).

## Why it exists

Retinal AI models mostly learn from photos taken on tabletop fundus cameras. The 20D lens on this rig is a clone that cost about £23. The question behind the rig is whether retinal risk models stay calibrated when the photos come from a cheap phone setup like this one. [calibration-shift](https://github.com/real-adi1806/calibration-shift) is the tool for measuring that calibration.

A hand-held phone gives a different photo every time. On this bench a rail and wedge keys fix every distance. The rig is built so a shot can be repeated and one thing changed at a time (repeatability itself is not measured yet): pupil size, focus, glare filter, phone settings.

## What it is not

- Not a camera for people. It has only ever photographed a model eye: a phone macro lens with a printed picture behind it.
- Not a medical device, and not for clinical use.
- Not a light safety result. Only the LED's electrical current has been measured. See [SAFETY.md](SAFETY.md) for what has to be measured before any human eye.
- Not compared with a real fundus camera, and no AI model has been run on its photos yet.

## How it works

![Side view of the light path, drawn to scale: phone camera and LED at -250 mm, floating image of the retina at -50 mm, 20D lens at 0, 9 mm pupil stop at 62.5 mm, model eye beyond](images/optics.png)

- The phone camera looks through the 20D lens at the model eye. The lens forms a floating, upside-down image of the retina in front of it, and the camera focuses on that image. For a model eye focused at infinity the image sits 50 mm in front of the lens.
- Phone glass to lens: 250 mm to start, adjustable from 150 to 350 mm. Solyman et al. (2022) used a Volk 20D at the same 25 cm from the phone.
- Lens to the model eye's pupil: 62.5 mm. At that distance the lens images the camera and the LED into the pupil.
- A 5 mm LED sits 11.2 mm below the camera centre, so its image lands 2.8 mm from the camera's in the pupil plane and both fit through one pupil. The Pixel 6 Pro's own torch sits 43.5 mm from the camera (measured), too far for that.

Every distance above comes from thin-lens arithmetic. The first focus readings agree with the 250 mm lens distance; the model eye itself needs adjusting ([Results so far](#results-so-far)).

## What it measures

The rig holds the geometry still. The LiveView app on the phone records, for every capture, a JSON file with the focus setting (dioptres), zoom, ISO, shutter time, camera id and pupil stop, plus the image checks on the preview frame at the moment of the tap:

- **Field circle:** the bright disc of the 20D in the picture, with its centre, its radius, and whether it touches the frame edge.
- **Sharpness (focus):** how much the green channel changes from pixel to pixel inside the field (the variance of its Laplacian), divided by the mean green level squared so a brighter picture does not score higher on its own. The app shows it as a fraction of the sharpest frame in the session; the JSON also keeps the raw score.
- **Glare:** the share of pixels inside the inner 90% of the field whose green value is clipped (245 out of 255 or more). The app warns above 0.4%.
- **Brightness:** the mean luma inside the same inner 90% of the field, from 0 to 1.

The browser live view shows the same checks and an estimated optic disc position. The checks are tested against a simulated feed with known answers, not against the rig. The repeatability protocol ([docs/REPEATABILITY.md](docs/REPEATABILITY.md)) compares these same JSON fields across reseats.

## Parts

### Printed

16 files in [`stl/`](stl), 19 parts. The number after `_x` in each file name is how many to print. See [Print](#print).

### Bought

| Part | Notes | Price |
|---|---|---|
| 20D double aspheric condensing lens | A Volk 20D or a clone. The saddle fits a 49.4 mm outer diameter with a 7.2 mm smooth band, measured on the clone used here | about £23 for the clone (listing price, November 2026, not re-checked) |
| Google Pixel 6 Pro | The cradle is shaped for it, without a case. No other phone fits | not listed |
| Clip-on phone macro lens, 37 mm thread | Becomes the model eye's lens | not checked |
| 5 mm warm white LED | The prototype uses The Pi Hut's ultra bright 5 mm warm white LED, 10 pack, SKU MMP-0172, listed at 3.2 to 3.8 V, 20 mA typical and 30 mA maximum, 14000 mcd | £1.50 for 10 (The Pi Hut, read 7 Dec 2026; the page does not say whether VAT is included) |
| 100 ohm resistor, 0.25 W | In series with the LED, always | not checked |
| 3 x AAA battery holder with switch and JST lead | 4.5 V from 3 alkaline cells | not checked |
| 3 alkaline AAA cells | All the same age | not checked |
| Jumper wires: 2 male-to-female, 1 female-to-female | Male pins push into the JST plug, so no soldering is needed | not checked |
| Linear polarising film, 0.25 mm, one adhesive side (optional) | For the crossed-polariser glare test | not checked |

### Tools and consumables

The build uses no screws or bolts. Parts press-fit, slide, or lock with the printed wedge keys.

| Item | What for | Needed |
|---|---|---|
| Multimeter | Check the LED current before first use | yes |
| Calipers | Check the targets printed at actual size (the 50 mm bar) | yes |
| Colour printer, matte white paper | Retina targets | yes |
| Scissors or a craft knife | Cut the 30 x 30 mm targets and the film pieces | yes |
| Tape | Target onto the retina sleeve; one wrap on any sliding part that feels loose; the film cap if it is loose | yes |
| Two small rubber bands | Over the pegs on each side of the lens cap, if the cap does not stay on by its own weight | optional |
| Glue | Only if the eye post is loose in the barrel's boss | optional |
| USB-C cable and a computer with the Android SDK | Build and install the app, copy captures off the phone | for the app |

## Print

| File | Qty | Lay it | Supports |
|---|---|---|---|
| 00-TEST-rail-coupon-60mm | 1 | flat base down | none |
| 01-rail-A, 02-rail-B | 1 each | flat base down | none |
| 03-phone-cradle | 1 | upside down, top lips on the bed | tree supports under the LED block and window edge |
| 04-carriage-base | 2 | groove down | none |
| 05-lens-post-and-saddle | 1 | on its flat side | as needed |
| 06-lens-cap | 1 | flat | none |
| 07-eye-post | 1 | standing, with a brim | none |
| 08-eye-barrel | 1 | standing on one end | under the post boss |
| 09-retina-sleeve | 1 | on its closed end | none |
| 10 to 13 pupil stops (9, 7, 5, 3 mm) | 1 each | front face down | none |
| 14-wedge-key | 3 | flat bottom face down | none |
| 15-LED-film-cap | 1 | front face down | none |

The files already lie in their print orientation, in millimetres. The prototype was printed in matte black PLA on an Ultimaker S5 with Cura 5.13.0: 0.2 mm layers, 0.4 mm nozzle, 20% infill, 1.2 mm walls (3 lines), 1.0 mm top and bottom. Cura put the set at about 17 h 25 min and 276 g, without the LED film cap.

- Print the test coupon, one carriage base and one wedge key first. The base should slide freely along the coupon and lock hard once you push the key in.
- Version 1 of the phone cradle was a mirror image of the real phone. The file here is the corrected one.
- Print the LED film cap only once you have the polarising film. Its slot assumes 0.25 mm film, so measure yours first.
- Sliding fits have 0.3 mm of clearance per face. Where one feels loose, put one wrap of tape on the inner part.

## Wire

![Circuit: 3 x AAA, 4.5 V, through a switch and a 100 ohm resistor to a 5 mm warm white LED; measured 16.3 to 16.7 mA](images/wiring.png)

1. LED long leg (+) to one end of the resistor. If the legs look the same length, use the meter's diode test to find which is which.
2. The resistor's other end to the holder's red wire.
3. LED short leg to the holder's black wire.
4. Before first use, measure the voltage across the resistor and divide it by the resistance. Expect 4 to 16 mA (calculated from the listed forward voltage and 4.2 to 4.8 V of cells). Over 20 mA, switch off and check the circuit.

A 150 ohm resistor would bring the prototype's current to about 11 mA (calculated).

## Assemble

1. **Fit test.** A carriage base on the test coupon slides freely; a wedge key pushed in locks it.
2. **Rails.** Lay rail A flat, ridge up. Hold rail B above the joint and press it straight down onto A's two tabs. The tabs only go in from above.
3. **LED.** Push it into the round hole on the front of the cradle's LED block, legs first, flange on the step, legs bent down and out of the slot underneath. Wire it and check the current.
4. **Phone.** Cradle at the far end of rail A, locked with a wedge key. Slide the bare phone in with the main rear camera over the 8 mm hole and the button edge up. The phone overhangs the cradle's foot by design.
5. **Lens.** A carriage base on rail B, the lens post in its socket, the 20D on the saddle's smooth band, the cap on top.
6. **Eye.** Press the eye post into the barrel's boss and stand it in the second carriage base. Put the macro lens into the front of the barrel and push the 9 mm pupil stop over its thread. Cut out a target, tape it to the outside of the retina sleeve's closed end with the printed side facing the lens, and slide the sleeve into the back of the barrel closed end first, about 26 mm sticking out to start.
7. **Distances.** 250 mm from the phone's back glass to the middle of the 20D, 62.5 mm from the middle of the 20D to the pupil stop. Lock each carriage with a wedge key.
8. **Focus.** Dim the room, LED on, phone torch off. In the LiveView app, zoom to 3x or more, then sweep focus until the retina image is sharp. Slide the retina sleeve to focus the model eye; tilt the 20D a few degrees to move reflections.

Steps 1 to 7, and a focus sweep, were done on the prototype by 2 December 2026. Sliding the retina sleeve to focus the model eye (step 8) has not been recorded.

## Model eye

The eye barrel holds a phone macro lens as the eye's lens and a printed retina target behind it. Sliding the retina sleeve focuses the eye, and the four pupil stops (9, 7, 5 and 3 mm) set the pupil size.

[`targets/retina-targets-A4.pdf`](targets/retina-targets-A4.pdf) holds a test chart (rings every 2 mm, a 10 mm resolution star, bars from 0.1 to 0.8 mm, grey and colour patches) and a synthetic fundus picture in two sizes (18.9 mm and 14.0 mm fields). The fundus picture is generated by code and shows no real person. Print the sheet at actual size on matte paper and check that the 50 mm bar measures 50 mm. The sheet also lists what a passing image looks like at each step.

## Use

### LiveView app (on the phone, in the rig)

[`liveview-app/`](liveview-app) is an Android app that runs on the phone in the cradle and owns the camera: manual focus in dioptres, zoom from 1x to 6x, centre-metered exposure or manual ISO and shutter, pupil stop tags, full resolution captures with a JSON settings file, and video.

```
cd liveview-app
./build.sh install      # build without Gradle and install over USB (needs JDK 17, Android SDK 34, USB debugging)
./pull.sh               # copy photos, clips and JSON off the phone into ../captures/<date>/
test/run-test.sh        # check the app's analysis code against the simulated feed
```

`pull.sh` writes into `captures/` inside this folder. Keep that folder out of any commit. Details, and what has and has not been tested, are in [`liveview-app/README.md`](liveview-app/README.md).

### Live view in a browser

[`liveview/`](liveview) runs the same checks in a browser page, with a 180 degree flip for the inverted image. It makes no network requests, and captures save straight to your computer.

```
sh liveview/start.sh     # serves http://localhost:8765 and opens it
```

The phone can feed it over USB in Android's webcam mode. That worked with the Pixel 6 Pro out of the rig on 26 November 2026. Once the phone sat in the rig, Android sent a "camera blocked" picture instead (tested 2 December 2026), which is why the app exists.

### Glare test (crossed polarisers)

![Glare test: three captures with the rig untouched. 1, no film. 2, film over the camera and over the LED, both axes the same way. 3, the camera piece turned 90 degrees, then one more capture with exposure re-metered](images/polariser-test.png)

Same focus, zoom and exposure for the first three captures. Comparing parallel with crossed separates the effect of polarisation from the light the film absorbs. The idea behind it: a reflection off a lens surface keeps the LED light's polarisation, while light scattered by the matte paper target mostly loses it, so a crossed film on the camera should dim the reflections far more than the retina image. That has not been tried on this rig. Model eye only. No results are in this repository yet.

### Repeatability test

[docs/REPEATABILITY.md](docs/REPEATABILITY.md) is the protocol: 10 seatings of the rig, 3 captures in each, and pass thresholds fixed before any data. After the run, copy the JSON files into one folder per seating (`seat-01` to `seat-10`) and run:

```
python3 analysis/repeatability.py repeat-run
```

It prints, for sharpness, brightness, glare and the field circle, the spread between seatings and within a seating, then a PASS or FAIL per threshold. It gives no verdict if the camera settings changed between captures or the run is too short. No run has been done yet.

## Results so far

All from one prototype, one Pixel 6 Pro, one 20D clone and one model eye.

**LED current.** 1.66 V across a 99.2 ohm resistor on fresh cells (16.7 mA), and 1.62 V (16.3 mA) a day later. That sits at the top of the calculated 4 to 16 mA band and under the LED's listed 20 mA typical and 30 mA maximum. The light itself has not been measured.

### First captures, 2 December 2026

The first two captures through the rig, kept as a record of where the build stands. Both are out of focus and show glare. The two JSON files the app saved are in [`data/first-captures-2026-12-02/`](data/first-captures-2026-12-02), with the clip's frame size, frame count and length as read by `ffprobe`. The clip itself is not in the repository.

**Focus** (LiveView app, main camera, 9 mm stop, phone 250 mm from the 20D; from [`liveview-app/README.md`](liveview-app/README.md) and the photo's JSON file):

| What | Sharpest at | Distance from the phone (calculated, 1 / dioptres) | Design |
|---|---|---|---|
| 20D lens rim | 4.00 D | 250 mm | 250 mm |
| Retina image | about 6.55 D (6.556 D reported) | about 153 mm | 200 mm (5.0 D) |

The rim reading agrees with the 250 mm lens distance. The retina image sat about 47 mm closer to the phone than designed. By thin-lens arithmetic that means light leaves the model eye diverging: the target sits closer to the macro lens than its focal length. By the same arithmetic the divergence at the pupil is large (about 25 D), so this is not a small error. The macro lens focal length was never measured, so the size of the error in millimetres cannot be stated. Sliding the retina sleeve outwards should bring the image back towards 5 D. That has not been recorded yet. The phone labels its own focus scale "approximate", so treat the millimetres as approximate too.

**First picture** (out of focus, with glare):

![First picture through the rig: the 20D lens rim, the model eye's printed synthetic fundus showing a branching vessel pattern on the right half, and several bright reflections in orange, white and blue, with a coloured arc at the bottom](images/first-capture-2026-12-02.jpg)

The model eye's printed synthetic fundus seen through the 20D at 5x zoom, focus 6.55 D, ISO 44, 1/158 s. Downscaled from 4032 x 3024 to 1200 x 900, otherwise unedited. The app's checks at the moment of capture: focus 37% of the session's sharpest frame, field off centre and touching the frame edge, glare on 1.9% of the field. A 10.4 second clip started 89 seconds later (1440 x 1080, 289 frames, about 28 fps); the checks at the moment recording started gave focus 65% of the session best and glare 4.6%. Where each reflection comes from has not been worked out. The pupil stop tag in the JSON files was left empty; the 9 mm stop is recorded in the app's README.

### Software, on a simulated feed (not the rig)

The browser live view found the field centre to within 0.36% of the field radius on all 360 frames, put the optic disc within 15% of the radius on 60 of 60 low-blur frames, ranked focus against true sharpness with a Spearman correlation of 0.921, and warned of glare on 48 of 48 glare frames and 0 of 308 others ([`liveview/test/RESULTS.md`](liveview/test/RESULTS.md)). The Android app's port passes the same four checks at both of its analysis sizes ([`liveview-app/test/RESULTS.md`](liveview-app/test/RESULTS.md)). Both tests were re-run on 9 December 2026 and gave the same accuracy numbers; only the timings changed.

### Not measured yet

The LED's light output, glare with crossed polarisers, the 7, 5 and 3 mm pupil stops, whether the same shot repeats after the rig is taken apart (protocol in [docs/REPEATABILITY.md](docs/REPEATABILITY.md)), any comparison with a real fundus camera, and any AI model run on the rig's photos.

## Limits

- One prototype, one phone, one lens, one model eye. Nothing here says how a second build would behave.
- The model eye is a phone macro lens and a flat printed target. Its focal length was never measured, and it has not been compared with the optics of a human eye.
- Apart from the 250 mm lens distance, the distances are thin-lens arithmetic, not measurements.
- The first pictures are out of focus and full of reflections.
- The cradle fits only a Pixel 6 Pro without a case.
- This repository holds STL files only. The Fusion design file is not included, so changing a part means editing the mesh.
- The code that drew the synthetic fundus targets is not included; only the printed PDF is.

## Licence

[CC BY-NC 4.0](LICENSE) for everything in this repository: print files, drawings, targets and code. You can use and adapt it for non-commercial work if you credit it. Designed in Autodesk Fusion under a student licence.

Not a medical device. Not for clinical use.

Adithya Krishnan · [a.r.krishnan@smd26.qmul.ac.uk](mailto:a.r.krishnan@smd26.qmul.ac.uk) · ORCID [0009-0009-5657-8227](https://orcid.org/0009-0009-5657-8227)
