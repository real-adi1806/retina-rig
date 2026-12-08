#!/bin/bash
# LiveView on the Mac: the phone's LiveView app in its own window, over the USB cable (scrcpy).
# Click its buttons with the mouse. Nothing is installed on the phone for this.
export PATH=/opt/homebrew/bin:$PATH
LOG="$HOME/Library/Logs/LiveView-mac.log"
if [ "$(adb get-state 2>/dev/null)" != "device" ]; then
  osascript -e 'display alert "LiveView" message "Phone not found. Plug the Pixel in over USB with USB debugging on, then open LiveView again."'
  exit 1
fi
exec scrcpy --start-app=com.adi.liveview --window-title=LiveView --no-audio --stay-awake --max-fps=30 >"$LOG" 2>&1
