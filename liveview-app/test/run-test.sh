#!/bin/bash
# Checks the app's own analysis code (Frames + Analyser) against the simulated feed's ground truth, on the Mac.
# Writes test/RESULTS.md. Exit 0 only if both runs pass.
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; export PATH=$JAVA_HOME/bin:$PATH
FEED=../../liveview/test
B=../build/test
rm -rf $B && mkdir -p $B/classes
python3 - "$FEED/ground-truth.json" > $B/truth.csv <<'PY'
import json, sys
g = json.load(open(sys.argv[1]))
print("frame,fcx,fcy,fr,dx,dy,sigma,sharp,glare,gain,bright")
for f in g["frames"]:
    fu, du = f["field_upright"], f["disc_upright"]
    print(",".join(str(v) for v in [f["frame"], fu["cx"], fu["cy"], fu["r"], du["x"], du["y"],
          f["defocus_sigma"], f["sharpness"], 1 if f["glare"] else 0, f["gain"], f["brightness"]]))
PY
# Upright = the stored video turned 180 degrees (the web test's "Flip 180"). Full-range YUV, as the camera gives.
ffmpeg -v error -i $FEED/test-feed.webm -vf "hflip,vflip,scale=384:288:flags=bilinear" -pix_fmt yuvj420p -f rawvideo $B/feed384.yuv || exit 1
ffmpeg -v error -i $FEED/test-feed.webm -vf "hflip,vflip" -pix_fmt yuvj420p -f rawvideo $B/feed640.yuv || exit 1
javac -nowarn -d $B/classes ../src/com/adi/liveview/Analyser.java ../src/com/adi/liveview/ImgProc.java \
  ../src/com/adi/liveview/Frames.java com/adi/liveview/AnalyserTest.java || exit 1
RUN="java -cp $B/classes com.adi.liveview.AnalyserTest"
{
  echo "# LiveView app: analysis test results"; echo
  echo "Run $(date '+%Y-%m-%d %H:%M'). Feed: liveview/test/test-feed.webm (synthetic, 360 frames), decoded by ffmpeg to full-range YUV 4:2:0 and fed through the app's own Frames.java and Analyser.java on the Mac JVM. Same four checks and thresholds as the web test (run-test.mjs). Passing says the port matches the simulation, not that it works on the physical rig."; echo
} > RESULTS.md
$RUN $B/feed384.yuv $B/truth.csv 384 288 1 640 "Web analysis size: 384 px, no binning" | tee -a RESULTS.md; A=${PIPESTATUS[0]}
$RUN $B/feed640.yuv $B/truth.csv 640 480 2 640 "Phone path: 640 px binned by 2 to 320 px" | tee -a RESULTS.md; P=${PIPESTATUS[0]}
rm -f $B/*.yuv
[ $A -eq 0 ] && [ $P -eq 0 ] && echo "ALL PASS" || { echo "FAILED"; exit 1; }
