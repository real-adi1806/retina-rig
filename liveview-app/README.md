# LiveView (Android app)

A camera app for the retina rig. It runs on the phone in the cradle, owns the rear camera itself, and shows the view through the 20D with the same checks as the browser live view: field circle and centring arrow, focus against the session best, brightness, and glare. Model eye bench test only. Not a medical device.

It exists because Android's USB webcam mode sends a "camera blocked" picture whenever the Pixel 6 Pro sits in the rig (tested 2 Dec 2026), while an app on the phone that owns the camera works there.

## What it does

- Rear main camera, landscape with the button edge up (a Rotate 180 button flips it).
- Manual focus in dioptres (0 to the lens limit, 9.52 D on the Pixel 6 Pro), zoom 1x to 6x, exposure auto with brightness and lock, or manual ISO and shutter. Auto exposure meters the centre of the view, so the dark room around the 20D does not wash the disc out.
- Pupil stop buttons (9, 7, 5, 3 mm) tag every capture.
- Capture: full resolution JPEG to `Pictures/LiveView`, with a JSON file (stop, focus set and reported, zoom, ISO, shutter, camera id, and the checks at the moment of the tap) to `Documents/LiveView`. Android does not let an app put JSON files in Pictures.
- Record: H.264 video to `Movies/LiveView`, with a JSON file.

## Use

```
./build.sh install      # build without Gradle (aapt2, javac, d8, apksigner) and install over USB
./pull.sh               # copy photos, clips and JSON off the phone over USB into ../captures/<date>/
mac/make-mac-app.sh     # makes ~/Applications/LiveView.app: the phone's LiveView in a window on the Mac (needs: brew install scrcpy)
test/run-test.sh        # checks the app's analysis code against the simulated feed's ground truth
```

Needs JDK 17 (`/opt/homebrew/opt/openjdk@17`), Android SDK platform 34 and build-tools 34.0.0, and USB debugging on the phone. `build.sh` signs with a key you supply (`RIG_KEYSTORE` and `RIG_KEYSTORE_PASS`, see the top README). A build signed with a different key cannot install over an existing copy (uninstall first).

## What has been tested (2 Dec 2026, Pixel 6 Pro, Android 17)

- Analysis code against ground truth: all four checks pass at both analysis sizes ([test/RESULTS.md](test/RESULTS.md)). The feed is synthetic, so this shows the port matches the simulation, not that the checks are right on a real eye.
- In the rig, with the model eye and the 9 mm stop: preview upright, the field circle locks onto the 20D disc from 3x zoom, the main camera stays active up to 6x, the 20D rim is sharpest at 4.00 D (phone 250 mm from the lens) and the target image at about 6.55 D. One capture (4032 by 3024 JPEG plus JSON) and one 10 second clip (1440 by 1080, about 28 fps) were saved and pulled over USB.
- Not tested: manual exposure in the rig, the 7, 5 and 3 mm stops, and Rotate 180.
