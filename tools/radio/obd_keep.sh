#!/system/bin/sh
# Auris HUD - OBD link watchdog for the K2401 radio.
#
# After the radio sleeps and wakes, its own Bluetooth stack (gocsdk_8800) can get stuck with the
# OBD serial link in "connecting" forever (logcat: "nwdbt: ... cur obd 1 connecting, so waiting",
# once per second). Nothing in the app can clear that. Killing the gocsdk child process does:
# its parent restarts it within ~20 s and the adapter connects again.
#
# This loop detects the stuck state and does exactly that, then restarts the HUD in its split
# window. It never acts during a phone call and waits 10 minutes between two repairs, so a car
# that simply has the adapter unpowered does not get its Bluetooth restarted over and over.
#
# Test: sh obd_keep.sh --force   (one repair right now, then exit)
PIDFILE=/data/local/tmp/obd_keep.pid
STUCK_SECS=40        # how long the link must stay "connecting" before we act
COOLDOWN=600         # seconds between two repairs
PKG=pl.bartek.aurishud

say() { log -t ObdKeep "$1"; }

in_call() {
  # gocsdk prints "... hfpcall(N) ..." every 5 s; N != 0 means a call is in progress
  C=$(logcat -d -t 300 nwdbt:D '*:S' 2>/dev/null | grep -o 'hfpcall([0-9]*)' | tail -n 1 | tr -dc '0-9')
  [ -n "$C" ] && [ "$C" != "0" ]
}

stuck_now() {
  # true when the last few seconds of the Bluetooth log are the "connecting, so waiting" loop
  N=$(logcat -d -t 60 nwdbt:D '*:S' 2>/dev/null | tail -n 12 | grep -c 'cur obd 1 connecting')
  [ "$N" -ge 3 ]
}

restore_split() {
  am force-stop $PKG >/dev/null 2>&1
  sleep 1
  sh /data/local/tmp/autoha.sh >/dev/null 2>&1
  sleep 7
  # autoha.sh sometimes leaves ZLINK inside the narrow left window on the first pass; a second pass fixes it
  if am stack list 2>/dev/null | grep 'com.zjinnova.zlink' | grep -q 'bounds=\[0,0\]'; then
    say "ZLINK landed in the HUD window - running autoha.sh again"
    sh /data/local/tmp/autoha.sh >/dev/null 2>&1
  fi
}

repair() {
  CHILD=""
  for P in $(pidof gocsdk_8800 2>/dev/null); do
    PP=$(sed -n 's/^PPid:[[:space:]]*//p' /proc/$P/status 2>/dev/null)
    [ "$PP" != "1" ] && CHILD=$P
  done
  if [ -z "$CHILD" ]; then
    say "stuck, but gocsdk child process not found - nothing done"
    return 1
  fi
  say "OBD link stuck in connecting - restarting Bluetooth stack (pid $CHILD)"
  kill "$CHILD" 2>/dev/null
  sleep 25
  restore_split
  say "repair finished"
  return 0
}

if [ "$1" = "--force" ]; then
  repair
  exit $?
fi

if [ -f "$PIDFILE" ]; then
  OLD=$(cat "$PIDFILE" 2>/dev/null)
  if [ -n "$OLD" ] && [ -d "/proc/$OLD" ]; then
    kill "$OLD" 2>/dev/null
    sleep 0.2
  fi
fi
echo $$ > "$PIDFILE"

STUCK=0
LAST_FIX=0
while true; do
  sleep 10
  if stuck_now; then
    STUCK=$((STUCK + 10))
  else
    STUCK=0
    continue
  fi
  [ "$STUCK" -lt "$STUCK_SECS" ] && continue
  NOW=$(date +%s)
  if [ $((NOW - LAST_FIX)) -lt "$COOLDOWN" ]; then
    continue
  fi
  if in_call; then
    say "stuck, but a phone call is active - waiting"
    continue
  fi
  LAST_FIX=$NOW
  STUCK=0
  repair
done
