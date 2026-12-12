#!/system/bin/sh
settings put system accelerometer_rotation 0
setprop persist.adb.tcp.port 5555
settings put global adb_enabled 1
settings put global enable_non_resizable_multi_window 1
settings put system user_rotation 1
settings put global force_resizable_activities 1
settings put global enable_freeform_support 0
settings delete global policy_control >/dev/null 2>&1
wm overscan 0,0,-48,0

settings put secure enabled_accessibility_services com.ogesture/.service.EdgeGestureAccessibilityService
settings put secure accessibility_enabled 1
am startservice pl.bartek.autoha/.BubbleService >/dev/null 2>&1
nohup /system/bin/sh /data/local/tmp/led_keep.sh </dev/null >/dev/null 2>&1 &

rm -f /data/system_ce/0/launch_params/priusfan.info.bthsd10_.main.xml 2>/dev/null

# Fast path: if Split-Screen Primary has HA AND Secondary exists without ZLINK5 in Primary
DSTACK=$(dumpsys activity containers | grep "mode=split-screen-primary" | head -n 1 | sed -E 's/.*stackId=([0-9]+).*/\1/')
ZIN_PRIMARY=""
if [ -n "$DSTACK" ]; then
  ZIN_PRIMARY=$(dumpsys activity containers | grep -A 4 "stackId=$DSTACK " | grep "com.zjinnova.zlink")
fi
SSTACK=$(dumpsys activity containers | grep "type=standard mode=split-screen-secondary" | head -n 1 | sed -E 's/.*stackId=([0-9]+).*/\1/')

if [ -n "$DSTACK" ] && [ -z "$ZIN_PRIMARY" ] && [ -n "$SSTACK" ] && dumpsys activity containers | grep -A 4 "stackId=$DSTACK " | grep -q "priusfan.info.bthsd10"; then
  ZTASK=$(dumpsys activity activities | grep -B 2 "com.zjinnova.zlink" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
  [ -n "$ZTASK" ] && am task resizeable "$ZTASK" 3 >/dev/null 2>&1
  [ -n "$ZTASK" ] && am stack move-task "$ZTASK" "$SSTACK" true >/dev/null 2>&1
  am start -f 0x10001000 --windowingMode 4 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
  am stack resize-docked-stack 0 0 340 720 0 0 340 720 >/dev/null 2>&1
  exit 0
fi

# Clean reset of any broken/stray Split-Screen or Freeform stacks
for S in $(dumpsys activity containers | grep -E "mode=freeform|mode=split-screen-primary" | sed -E 's/.*stackId=([0-9]+).*/\1/'); do
  am stack remove "$S" >/dev/null 2>&1
done
sleep 0.3

# 1. Start ZLINK5 FIRST in fullscreen so it gets its own standard stack (becomes split-screen-secondary)
ZTASK=$(dumpsys activity activities | grep -B 2 "com.zjinnova.zlink" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
if [ -z "$ZTASK" ]; then
  am start --windowingMode 1 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
  sleep 0.8
  ZTASK=$(dumpsys activity activities | grep -B 2 "com.zjinnova.zlink" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
fi
[ -n "$ZTASK" ] && am task resizeable "$ZTASK" 3 >/dev/null 2>&1

# 2. Go Home, create Split-Screen Primary cleanly, and IMMEDIATELY resize to 340px BEFORE starting HA!
input keyevent KEYCODE_HOME >/dev/null 2>&1
sleep 0.3
am force-stop com.nwd.filemanager >/dev/null 2>&1
am start --windowingMode 3 -n com.nwd.filemanager/.FileManager >/dev/null 2>&1
sleep 0.7
DSTACK=$(dumpsys activity containers | grep "mode=split-screen-primary" | head -n 1 | sed -E 's/.*stackId=([0-9]+).*/\1/')
am stack resize-docked-stack 0 0 340 720 0 0 340 720 >/dev/null 2>&1
sleep 0.3

# 3. Launch HA freshly inside the ALREADY 340px-wide pane so gauges scale cleanly without clipping!
am force-stop priusfan.info.bthsd10 >/dev/null 2>&1
am start --windowingMode 3 -n priusfan.info.bthsd10/.main >/dev/null 2>&1
sleep 0.7
HTASK=$(dumpsys activity activities | grep -B 2 "priusfan.info.bthsd10" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
[ -n "$HTASK" ] && [ -n "$DSTACK" ] && am stack move-task "$HTASK" "$DSTACK" true >/dev/null 2>&1

# 4. Bring ZLINK5 to front in Split-Screen Secondary (right) and confirm 340px
am start -f 0x10001000 --windowingMode 4 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
sleep 0.5
am stack resize-docked-stack 0 0 340 720 0 0 340 720 >/dev/null 2>&1