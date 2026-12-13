#!/system/bin/sh
# Split-screen keeper for the K2401 radio (runs as root, started from autoha.sh).
#
# While Auris HUD is docked on the left (split-screen-primary) it keeps two invariants:
#   1. the HUD column is exactly HUD_W px wide (Home / app switches make SystemUI snap it to 50% or minimize it),
#   2. the HUD is the only task in the left window (radio apps started from the launcher, e.g. DSP,
#      land on top of the HUD - they are moved to the right window instead).
#   3. a HUD opened fullscreen (launcher icon) is put back into the narrow left window with ZLINK on
#      the right, by running autoha.sh - fullscreen would show the old wide layout.
#
# Log: logcat -s SplitKeep
PIDFILE=/data/local/tmp/split_keep.pid
HUD_PKG=pl.bartek.aurishud
if [ -f "$PIDFILE" ]; then
  OLD=$(cat "$PIDFILE" 2>/dev/null)
  if [ -n "$OLD" ] && [ "$OLD" != "$$" ] && [ -d "/proc/$OLD" ]; then
    kill "$OLD" 2>/dev/null
    sleep 0.2
  fi
fi
echo $$ > "$PIDFILE"
FULL=0

while true; do
  HUD_W=$(sed -n 's/^HUD_W=//p' /data/local/tmp/autoha.sh 2>/dev/null | head -n 1)
  [ -z "$HUD_W" ] && HUD_W=285

  # One line per fact:  P <stackId> <rightEdge> | S <stackId> | T <stackId> <taskId> <package>
  STATE=$(am stack list 2>/dev/null | awk '
    /^Stack id=/ {
      id = $2; sub("id=", "", id)
      right = $3; sub(/.*\]\[/, "", right); sub(/,.*/, "", right)
      mode = ""
    }
    /mWindowingMode=split-screen-primary/ { mode = "P"; print "P", id, right }
    /mWindowingMode=split-screen-secondary/ { if ($0 ~ /mActivityType=standard/) { mode = "S"; print "S", id } }
    /^  taskId=/ {
      t = $1; sub("taskId=", "", t); sub(":", "", t)
      p = $2; sub("/.*", "", p)
      if (mode == "P") print "T", id, t, p
      if (mode != "P" && $0 ~ /bounds=\[0,0\]\[1280,720\]/ && $0 ~ /visible=true/) print "F", p
    }')

  # HUD visible fullscreen on two checks in a row -> restore the split (at most once per 20 s)
  if echo "$STATE" | grep -q "^F $HUD_PKG\$"; then
    FULL=$((FULL + 1))
    NOW=$(date +%s)
    # autoha.sh starts a fresh keeper, so the time of the last restore is kept in a file
    LAST_DOCK=$(cat /data/local/tmp/split_keep.lastdock 2>/dev/null)
    case "$LAST_DOCK" in ''|*[!0-9]*) LAST_DOCK=0 ;; esac
    if [ "$FULL" -ge 2 ] && [ $((NOW - LAST_DOCK)) -ge 20 ]; then
      echo "$NOW" > /data/local/tmp/split_keep.lastdock
      FULL=0
      log -t SplitKeep "HUD is fullscreen - restoring split"
      sh /data/local/tmp/autoha.sh >/dev/null 2>&1
      continue
    fi
  else
    FULL=0
  fi

  PID_=$(echo "$STATE" | awk '$1=="P"{print $2; exit}')
  if [ -n "$PID_" ] && echo "$STATE" | grep -q "^T $PID_ [0-9]* $HUD_PKG\$"; then
    RIGHT=$(echo "$STATE" | awk '$1=="P"{print $3; exit}')
    SEC=$(echo "$STATE" | awk '$1=="S"{print $2; exit}')
    MOVED=0
    if [ -n "$SEC" ]; then
      for T in $(echo "$STATE" | awk -v h="$HUD_PKG" '$1=="T" && $4!=h {print $3}'); do
        am stack move-task "$T" "$SEC" true >/dev/null 2>&1
        log -t SplitKeep "moved task $T from HUD window to stack $SEC"
        MOVED=1
        LAST=$T
      done
    fi
    if [ "$MOVED" = "1" ] || [ "$RIGHT" != "$HUD_W" ]; then
      [ "$MOVED" = "1" ] && sleep 0.3
      am stack resize-docked-stack 0 0 "$HUD_W" 720 0 0 "$HUD_W" 720 >/dev/null 2>&1
      log -t SplitKeep "HUD width $RIGHT -> $HUD_W"
      if [ "$MOVED" = "1" ]; then
        # Without this the system leaves the "pick an app" recents list on the right instead of the moved app
        sleep 0.3
        am task focus "$LAST" >/dev/null 2>&1
        log -t SplitKeep "focused task $LAST"
      fi
      # After ignition on the dock comes back from its minimized state and the system shows its
      # "pick the second app" recents list on the right. If that list is what is visible right after
      # a width correction, ZLINK is put in front instead. Recents opened by the user's gesture do
      # not change the dock width, so they are left alone.
      if [ "$MOVED" != "1" ]; then
        sleep 0.6
        SL=$(am stack list 2>/dev/null)
        if echo "$SL" | grep "recents.RecentsActivity" | grep -q "visible=true"; then
          ZT=$(echo "$SL" | sed -n 's/.*taskId=\([0-9]*\): com\.zjinnova\.zlink\/.*/\1/p' | head -n 1)
          if [ -n "$ZT" ]; then
            am task focus "$ZT" >/dev/null 2>&1
            log -t SplitKeep "recents picker was on the right - ZLINK $ZT put in front"
          fi
        fi
      fi
    fi
  fi
  sleep 0.7
done
