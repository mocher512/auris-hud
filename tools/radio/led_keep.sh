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
MIN_B=60          # panel is effectively black below this (key_system_min_backlight=60; 45 looked switched off)
PREV_MODE=
LAST_B=
GRACE=0
saved_bright() {
  V=$(cat "/data/local/tmp/bright_$1" 2>/dev/null)
  case "$V" in ''|*[!0-9]*) V= ;; esac
  if [ -z "$V" ] || [ "$V" -lt "$MIN_B" ] || [ "$V" -gt 255 ]; then
    if [ "$1" = "night" ] || [ "$1" = "auto1" ]; then V=75; else V=255; fi
  fi
  echo "$V"
}
while true; do
  # 1. Keep physical button LEDs ON only when car ACC/MCU is active and display is ON
  MCU=$(getprop sys.nwd.mcu.state 2>/dev/null)
  BL=$(settings get system mcu_back_light_state 2>/dev/null)
  if [ "$MCU" = "1" ] && [ "$BL" = "1" ]; then
    if [ "$(cat /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null)" != "1" ]; then
      echo 1 > /sys/devices/platform/nwdpower/led_ctrl 2>/dev/null
    fi
    # 2. Day/Night brightness with memory: each mode keeps the last brightness the user set in it
    #    (files bright_<profile>, raw 0..255), see 2b.
    DMODE=$(cat /data/local/tmp/display_mode 2>/dev/null)
    # 2a. Android Auto day/night look. ZLINK darkens the map on the broadcast OUT_DARK_START (the radio
    #     sends it when the headlights go on and notes it in rw.out.dark). In the forced modes the
    #     chosen look is sent again whenever the radio changed it (headlights switched).
    WANT=
    [ "$DMODE" = "night" ] && WANT=1
    [ "$DMODE" = "day" ] && WANT=0
    if [ -n "$WANT" ] && [ "$(getprop rw.out.dark)" != "$WANT" ]; then
      if [ "$WANT" = "1" ]; then
        am broadcast -a com.zjinnova.zlink.action.OUT_DARK_START >/dev/null 2>&1
      else
        am broadcast -a com.zjinnova.zlink.action.OUT_DARK_STOP >/dev/null 2>&1
      fi
      setprop rw.out.dark "$WANT"
    fi
    # 2b. Brightness memory. Four profiles, each keeps the last brightness set while it was active:
    #     day, night (forced modes), auto0 / auto1 (AUTO with headlights off / on).
    PROF=$DMODE
    if [ "$PROF" != "day" ] && [ "$PROF" != "night" ]; then
      PROF=auto$(cat /sys/class/switch/ill_det_switch/state 2>/dev/null)
      [ "$PROF" = "auto1" ] || PROF=auto0
    fi
    if [ "$PROF" != "$PREV_MODE" ]; then
      TB=$(saved_bright "$PROF")
      settings put system screen_brightness "$TB" 2>/dev/null
      LAST_B=$TB
      GRACE=3     # the radio sets its own brightness right after a headlight change - not a user choice
    else
      CB=$(settings get system screen_brightness 2>/dev/null)
      case "$CB" in ''|*[!0-9]*) CB=$LAST_B ;; esac
      if [ "$GRACE" -gt 0 ]; then
        GRACE=$((GRACE - 1))
        [ "$CB" != "$LAST_B" ] && settings put system screen_brightness "$LAST_B" 2>/dev/null
      elif [ "$CB" != "$LAST_B" ]; then
        # changed by the user (slider) - make sure it is not a mode switch in progress
        sleep 1
        M2=$(cat /data/local/tmp/display_mode 2>/dev/null)
        if [ "$M2" = "$DMODE" ]; then
          CB=$(settings get system screen_brightness 2>/dev/null)
          case "$CB" in ''|*[!0-9]*) CB=$LAST_B ;; esac
          if [ "$CB" -lt "$MIN_B" ]; then
            CB=$MIN_B
            settings put system screen_brightness "$CB" 2>/dev/null
          fi
          [ "$CB" -gt 255 ] && CB=255
          echo "$CB" > "/data/local/tmp/bright_$PROF"
          LAST_B=$CB
        fi
      fi
    fi
    PREV_MODE=$PROF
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