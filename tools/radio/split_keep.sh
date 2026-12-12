#!/system/bin/sh
# Split-screen keeper for the K2401 radio (runs as root, started from autoha.sh).
#
# While Auris HUD is docked on the left (split-screen-primary) it keeps two invariants:
#   1. the HUD column is exactly HUD_W px wide (Home / app switches make SystemUI snap it to 50% or minimize it),
#   2. the HUD is the only task in the left window (radio apps started from the launcher, e.g. DSP,
#      land on top of the HUD - they are moved to the right window instead).
# When the HUD is not docked (fullscreen use), it does nothing.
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
    }')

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
    fi
  fi
  sleep 0.7
done
