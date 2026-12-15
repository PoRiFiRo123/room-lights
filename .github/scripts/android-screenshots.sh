#!/usr/bin/env bash
# Runs inside the emulator job: start the demo bridge, install the APK, screenshot each tab.
set -x
pip install -q aiohttp pyyaml numpy paho-mqtt >/dev/null 2>&1 || pip install -q --break-system-packages aiohttp pyyaml numpy paho-mqtt
python3 bridge.py --demo --port 8090 > /tmp/bridge.log 2>&1 &
sleep 4
adb install -r Lights.apk
mkdir -p shots-android
for tab in home lights scenes groups settings; do
  adb shell am force-stop tech.nishitrk.lights
  adb shell am start -n tech.nishitrk.lights/.MainActivity --es demoHost http://10.0.2.2:8090 --es tab $tab
  sleep 9
  adb exec-out screencap -p > shots-android/$tab.png
done
ls -la shots-android
