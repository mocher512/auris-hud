#!/system/bin/sh
HUD_W=195
# One run at a time. The bubble can fire this script several times within a second; parallel runs
# fight over the windows (launcher ends up on the right) and leave two copies of every keeper.
LOCK=/data/local/tmp/autoha.lock
NOW=$(date +%s)
LAST=$(cat "$LOCK" 2>/dev/null)
case "$LAST" in ''|*[!0-9]*) LAST=0 ;; esac
[ $((NOW - LAST)) -ge 0 ] && [ $((NOW - LAST)) -lt 3 ] && exit 0
echo "$NOW" > "$LOCK"

# Quick return (about 1 s): the HUD is still docked on the left and ZLINK is alive somewhere on the
# right - typical after peeking at another app (DSP, settings, launcher) and tapping the bubble.
# Only ZLINK is brought back to the front; the slow system setup below (each "settings put" costs
# ~0.4 s, ~8 s in total) is skipped because the keepers that need it are already running.
ZMAIN=com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity
KP=$(cat /data/local/tmp/split_keep.pid 2>/dev/null)
if [ -n "$KP" ] && [ -d "/proc/$KP" ]; then
  STK=$(am stack list 2>/dev/null)
  HUDLINE=$(echo "$STK" | grep "taskId=.*: pl.bartek.aurishud/" | head -n 1)
  QZ=$(echo "$STK" | awk '/^Stack id=/{sid=$2; sub("id=","",sid)} /taskId=[0-9]+: com.zjinnova.zlink\//{t=$1; sub("taskId=","",t); sub(":","",t); print sid, t; exit}')
  QZSTACK=${QZ% *}
  QZTASK=${QZ#* }
  QHSTACK=$(echo "$STK" | awk '/^Stack id=/{sid=$2; sub("id=","",sid)} /taskId=[0-9]+: pl.bartek.aurishud\//{print sid; exit}')
  if echo "$HUDLINE" | grep -q "bounds=\[0,0\]\[[0-9]*,720\]" && ! echo "$HUDLINE" | grep -q "bounds=\[0,0\]\[1280,720\]" \
     && [ -n "$QZ" ] && [ "$QZSTACK" != "$QHSTACK" ]; then
    # Apps left behind in the HUD window (a DSP or settings screen opened from the launcher lands
    # there) go UNDER ZLINK in the right window. Otherwise the keeper moves them there a moment
    # later and puts them on top - the navigation comes back and is covered again.
    for FT in $(echo "$STK" | awk -v H="$QHSTACK" '/^Stack id=/{sid=$2; sub("id=","",sid)} /taskId=[0-9]+: /{ if (sid==H && $2 !~ /^pl\.bartek\.aurishud\//) {t=$1; sub("taskId=","",t); sub(":","",t); print t} }'); do
      am stack move-task "$FT" "$QZSTACK" false >/dev/null 2>&1
    done
    # ZLINK is only brought to the front, the same way as picking it from the recents list.
    # It must NOT be started again with "am start -f 0x10001000": that flag means "launch in the
    # window next to the focused one", so with another app focused on the right ZLINK went into the
    # narrow HUD window and back - and that resize dropped the Android Auto session every time.
    am stack move-task "$QZTASK" "$QZSTACK" true >/dev/null 2>&1
    am task focus "$QZTASK" >/dev/null 2>&1
    am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
    sleep 0.3
    am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
    exit 0
  fi
fi
# Last step of every full setup: bring ZLINK to the front of the right window. Docking the HUD opens
# the system's "pick the second app" recents list on the right, and it sometimes stays on top of ZLINK.
zlink_front() {
  ZT=$(am stack list 2>/dev/null | sed -n 's/.*taskId=\([0-9]*\): com\.zjinnova\.zlink\/.*/\1/p' | head -n 1)
  [ -n "$ZT" ] && am task focus "$ZT" >/dev/null 2>&1
}
settings put system accelerometer_rotation 0
setprop persist.adb.tcp.port 5555
setprop persist.sys.adb.tcp.port 5555
setprop persist.service.adb.enable 1
setprop persist.sys.usb.config adb
settings put global adb_enabled 1
settings put global enable_non_resizable_multi_window 1
settings put system user_rotation 1
settings put global force_resizable_activities 1
settings put global enable_freeform_support 0
settings delete global policy_control >/dev/null 2>&1
wm overscan 0,0,-48,0

settings put secure enabled_accessibility_services com.ogesture/.service.EdgeGestureAccessibilityService
settings put secure accessibility_enabled 1
# The old round bubble (pl.bartek.autoha BubbleService) is retired: the pill and the top grip are drawn by Auris HUD.
nohup /system/bin/sh /data/local/tmp/led_keep.sh </dev/null >/dev/null 2>&1 &
nohup /system/bin/sh /data/local/tmp/split_keep.sh </dev/null >/dev/null 2>&1 &
# Wi-Fi/hotspot switch log: records who turns Wi-Fi or the hotspot on/off (package + uid) into
# /data/local/tmp/wifi_who.log, so "something keeps killing my Wi-Fi" can be answered afterwards.
if ! ps -A -o ARGS | grep -q "[w]ifi_who_marker"; then
  nohup /system/bin/sh -c 'logcat -v time WifiService:V WifiController:V SoftApManager:V WifiApConfigStore:V hostapd:V Tethering:V "*:S" | grep --line-buffered -v -E "startScan|wifi_who_marker_never" >> /data/local/tmp/wifi_who.log' </dev/null >/dev/null 2>&1 &
fi
# The OBD link watchdog (obd_keep.sh) is NOT started any more: restarting the Bluetooth stack while the
# phone keeps retrying wireless Android Auto only prolonged the outage (see docs/KOMPENDIUM.md).
OK_PID=$(cat /data/local/tmp/obd_keep.pid 2>/dev/null)
[ -n "$OK_PID" ] && [ -d "/proc/$OK_PID" ] && kill "$OK_PID" 2>/dev/null
am startservice com.nwd.audioset/com.nwd.dsp.uitls.DspServices >/dev/null 2>&1

# Ensure Hybrid Assistant is stopped so Bluetooth ELM is free
am force-stop priusfan.info.bthsd10 >/dev/null 2>&1

# Ensure ZLINK5 task is resizable
ZTASK=$(dumpsys activity activities | grep -B 2 "com.zjinnova.zlink" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
[ -n "$ZTASK" ] && am task resizeable "$ZTASK" 3 >/dev/null 2>&1

# If ZLINK5 got trapped in split-screen-primary, remove that broken primary stack cleanly!
DSTACK=$(dumpsys activity containers | grep "mode=split-screen-primary" | head -n 1 | sed -E 's/.*stackId=([0-9]+).*/\1/')
if [ -n "$DSTACK" ] && dumpsys activity containers | grep -A 6 "stackId=$DSTACK " | grep -q "com.zjinnova.zlink"; then
  am stack remove "$DSTACK" >/dev/null 2>&1
  sleep 0.2
  DSTACK=""
fi

# Fast path: Auris HUD is cleanly in split-screen-primary (and ZLINK5 is NOT in primary)
if [ -n "$DSTACK" ] && dumpsys activity containers | grep -A 6 "stackId=$DSTACK " | grep -q "pl.bartek.aurishud"; then
  SSTACK=$(dumpsys activity containers | grep "type=standard mode=split-screen-secondary" | head -n 1 | sed -E 's/.*stackId=([0-9]+).*/\1/')
  [ -n "$ZTASK" ] && [ -n "$SSTACK" ] && am stack move-task "$ZTASK" "$SSTACK" true >/dev/null 2>&1
  am start -f 0x10001000 --windowingMode 3 -n pl.bartek.aurishud/.MainActivity >/dev/null 2>&1
  am start -f 0x10001000 --windowingMode 4 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
  am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
  sleep 0.35
  am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
  zlink_front
  exit 0
fi

# Clean launch: make sure ZLINK5 is in standard fullscreen first, then dock Auris HUD on left!
if [ -z "$ZTASK" ]; then
  am start --windowingMode 1 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
  sleep 0.6
  ZTASK=$(dumpsys activity activities | grep -B 2 "com.zjinnova.zlink" | grep "TaskRecord" | head -n 1 | sed -E 's/.*#([0-9]+).*/\1/')
  [ -n "$ZTASK" ] && am task resizeable "$ZTASK" 3 >/dev/null 2>&1
fi

HSTACK=$(dumpsys activity containers | grep "A=pl.bartek.aurishud" | head -n 1 | sed -E 's/.*StackId=([0-9]+).*/\1/')
[ -n "$HSTACK" ] && am stack remove "$HSTACK" >/dev/null 2>&1
sleep 0.15

am start --windowingMode 3 -n pl.bartek.aurishud/.MainActivity >/dev/null 2>&1
sleep 0.45
am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
sleep 0.25
am start -f 0x10001000 --windowingMode 4 -n com.zjinnova.zlink/com.zjinnova.android.zlink.features.main.MainActivity >/dev/null 2>&1
sleep 0.3
am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
sleep 0.5
am stack resize-docked-stack 0 0 $HUD_W 720 0 0 $HUD_W 720 >/dev/null 2>&1
zlink_front
sleep 1.5
zlink_front
