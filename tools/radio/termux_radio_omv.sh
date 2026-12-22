#!/data/data/com.termux/files/usr/bin/bash
# One-tap Termux / Termux:Widget bridge: Radio K2401 (Wi-Fi AP) -> OMV (Tailscale 100.97.90.54)
# Usage:
#   bash radio_omv.sh              # auto-detects radio Wi-Fi gateway IP
#   bash radio_omv.sh 192.168.43.1 # explicit radio IP
#
# Install as a 1-tap home screen shortcut (Termux:Widget):
#   mkdir -p ~/.shortcuts && cp /sdcard/Download/radio_omv.sh ~/.shortcuts/Radio-OMV.sh && chmod +x ~/.shortcuts/Radio-OMV.sh

set -u
OMV_HOST="100.97.90.54"
OMV_USER="root"
REMOTE_PORT="5556"
RADIO_ADB_PORT="5555"

RADIO_IP="${1:-}"
if [ -z "$RADIO_IP" ]; then
    # Auto-detect Wi-Fi gateway IP (radio AP during Wireless Android Auto)
    RADIO_IP="$(ip route show dev wlan0 2>/dev/null | awk '/default/ {print $3; exit}')"
fi
if [ -z "$RADIO_IP" ]; then
    RADIO_IP="$(ip route 2>/dev/null | awk '/wlan0/ && /src/ {split($1,a,"."); if (a[1]==192 || a[1]==10 || a[1]==172) {print a[1]"."a[2]"."a[3]".1"; exit}}')"
fi
if [ -z "$RADIO_IP" ]; then
    RADIO_IP="192.168.43.1"
fi

echo "========================================"
echo "  Auris HUD — Mostek Radio -> OMV"
echo "========================================"
echo "Radio (ADB): ${RADIO_IP}:${RADIO_ADB_PORT}"
echo "OMV (TS)   : ${OMV_USER}@${OMV_HOST}:${REMOTE_PORT}"
echo ""

if ! command -v ssh >/dev/null 2>&1; then
    echo "Brak openssh w Termux! Instaluję: pkg install -y openssh"
    pkg install -y openssh || exit 1
fi

echo "Łączę tunel przez Tailscale..."
echo "(Gdy połączy, OMV widzi radio pod 127.0.0.1:${REMOTE_PORT})"
echo "Naciśnij Ctrl+C aby zamknąć tunel."
echo ""

while true; do
    ssh -N \
        -o ServerAliveInterval=15 \
        -o ServerAliveCountMax=3 \
        -o ExitOnForwardFailure=yes \
        -o ConnectTimeout=10 \
        -R "${REMOTE_PORT}:${RADIO_IP}:${RADIO_ADB_PORT}" \
        "${OMV_USER}@${OMV_HOST}"
    RC=$?
    echo "[$(date +%H:%M:%S)] Tunel przerwany (kod $RC) — ponawiam za 5 s (Ctrl+C aby wyjść)..."
    sleep 5
done
