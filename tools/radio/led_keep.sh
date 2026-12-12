#!/system/bin/sh
PIDFILE=/data/local/tmp/led_keep.pid
if [ -f "$PIDFILE" ]; then
  OLD=$(cat "$PIDFILE" 2>/dev/null)
  if [ -n "$OLD" ] && [ -d "/proc/$OLD" ]; then
    kill "$OLD" 2>/dev/null
    sleep 0.2
  fi
fi
echo $$ > "$PIDFILE"
chmod 666 /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null
TICK=0
while true; do
  # 1. Keep physical button LEDs ON only when car ACC/MCU is active and display is ON
  MCU=$(getprop sys.nwd.mcu.state 2>/dev/null)
  BL=$(settings get system mcu_back_light_state 2>/dev/null)
  if [ "$MCU" = "1" ] && [ "$BL" = "1" ]; then
    if [ "$(cat /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null)" != "1" ]; then
      echo 1 > /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null
    fi
    # 2. Enforce forced Day/Night brightness using the radio's own day/night settings
    DMODE=$(cat /data/local/tmp/display_mode 2>/dev/null)
    if [ "$DMODE" = "day" ]; then
      DP=$(settings get system mcu_back_light_day 2>/dev/null)
      case "$DP" in ''|*[!0-9]*) DP=100 ;; esac
      [ "$DP" -lt 5 ] || [ "$DP" -gt 100 ] && DP=100
      TB=$((DP * 255 / 100))
      CB=$(settings get system screen_brightness 2>/dev/null)
      [ "$CB" != "$TB" ] && settings put system screen_brightness "$TB" 2>/dev/null
    elif [ "$DMODE" = "night" ]; then
      NP=$(settings get system mcu_back_light_night 2>/dev/null)
      # mcu_back_light_night can hold garbage (seen: -1371154) -> never drive the backlight with it
      case "$NP" in ''|*[!0-9]*) NP=40 ;; esac
      [ "$NP" -lt 5 ] || [ "$NP" -gt 100 ] && NP=40
      TB=$((NP * 255 / 100))
      CB=$(settings get system screen_brightness 2>/dev/null)
      [ "$CB" != "$TB" ] && settings put system screen_brightness "$TB" 2>/dev/null
    fi
  else
    if [ "$(cat /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null)" != "0" ]; then
      echo 0 > /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null
    fi
  fi

  TICK=$((TICK + 1))
  if [ "$TICK" -ge 4 ]; then
    TICK=0
    if [ "$(settings get secure accessibility_enabled 2>/dev/null)" != "1" ]; then
      settings put secure enabled_accessibility_services com.ogesture/.service.EdgeGestureAccessibilityService
      settings put secure accessibility_enabled 1
    fi
  fi
  sleep 2
done