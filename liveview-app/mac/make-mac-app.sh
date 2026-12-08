#!/bin/bash
# Builds ~/Applications/LiveView.app (a Dock and Spotlight app that runs mac/LiveView.sh). Needs: brew install scrcpy.
set -e
cd "$(dirname "$0")"
APP="$HOME/Applications/LiveView.app"
rm -rf "$APP" && mkdir -p "$APP/Contents/MacOS"
cp LiveView.sh "$APP/Contents/MacOS/LiveView" && chmod +x "$APP/Contents/MacOS/LiveView"
cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleName</key><string>LiveView</string>
  <key>CFBundleDisplayName</key><string>LiveView</string>
  <key>CFBundleIdentifier</key><string>com.adi.liveview.mac</string>
  <key>CFBundleExecutable</key><string>LiveView</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
</dict></plist>
PLIST
echo "Built $APP"
