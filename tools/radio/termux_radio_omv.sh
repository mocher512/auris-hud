#!/data/data/com.termux/files/usr/bin/bash
# One-tap Termux bridge: Radio K2401 (Wi-Fi AP) -> OMV (Tailscale 100.97.90.54)
# Usage:
#   r                  # auto-detects radio Wi-Fi gateway IP
#   r 192.168.x.y      # explicit radio IP (e.g. when phone is hotspot)

set -u
trap 'echo ""; echo "Tunel zamknięty."; exit 0' INT TERM
OMV_HOST="100.97.90.54"
OMV_USER="root"
REMOTE_PORT="5556"
RADIO_ADB_PORT="5555"

RADIO_IP="${1:-}"
SRC_NOTE=""
if [ -n "$RADIO_IP" ]; then
    SRC_NOTE="podane ręcznie"
else
    # 1. Try per-interface routing tables (Android puts wlan0 default route outside main table)
    RADIO_IP="$(ip route show table all 2>/dev/null | awk '/default/ && /dev wlan/ {print $3; exit}')"
    [ -n "$RADIO_IP" ] && SRC_NOTE="wykryto z trasy wlan"
fi
if [ -z "$RADIO_IP" ]; then
    # 2. Fallback: read phone's own IPv4 on wlan* (works on Android 11-16!) -> gateway is .1
    MY_WLAN_IP="$(ip -4 addr show 2>/dev/null | awk '/inet / && /wlan/ {split($2,a,"/"); print a[1]; exit}')"
    if [ -z "$MY_WLAN_IP" ] && command -v ifconfig >/dev/null 2>&1; then
        MY_WLAN_IP="$(ifconfig wlan0 2>/dev/null | awk '/inet / {gsub("addr:",""); print $2; exit}')"
    fi
    if [ -n "$MY_WLAN_IP" ]; then
        RADIO_IP="$(echo "$MY_WLAN_IP" | awk -F. '{print $1"."$2"."$3".1"}')"
        SRC_NOTE="wykryto z podsieci Wi-Fi (${MY_WLAN_IP} -> .1)"
    fi
fi

echo "========================================"
echo "  Auris HUD — Mostek Radio -> OMV"
echo "========================================"

if [ -z "$RADIO_IP" ]; then
    RADIO_IP="192.168.43.1"
    echo "⚠ Nie wykryto IP radia na Wi-Fi!"
    echo "  Używam domyślnego: ${RADIO_IP}:${RADIO_ADB_PORT}"
    echo "  (Jeśli radio ma inne IP, użyj: r 192.168.x.y)"
else
    echo "✅ IP radia: ${RADIO_IP}:${RADIO_ADB_PORT} (${SRC_NOTE})"
fi

# Quick 2s TCP check whether radio ADB port is actually reachable right now
if timeout 2 bash -c "</dev/tcp/${RADIO_IP}/${RADIO_ADB_PORT}" 2>/dev/null; then
    echo "✅ Radio odpowiada na porcie ADB ${RADIO_ADB_PORT}!"
else
    echo "⚠ Radio jeszcze nie odpowiada na ${RADIO_IP}:${RADIO_ADB_PORT}"
    echo "  (Sprawdź czy jesteś połączony z Wi-Fi radia lub podaj IP: r 192.168.x.y)"
fi

echo "OMV (TS)   : ${OMV_USER}@${OMV_HOST}:${REMOTE_PORT}"
echo ""

if ! command -v ssh >/dev/null 2>&1; then
    echo "Brak openssh w Termux! Instaluję: pkg install -y openssh"
    pkg install -y openssh || exit 1
fi

echo "Zwalniam stary port ${REMOTE_PORT} na OMV (jeśli wisiał)..."
ssh -o ConnectTimeout=8 "${OMV_USER}@${OMV_HOST}" "fuser -k ${REMOTE_PORT}/tcp 2>/dev/null || true" 2>/dev/null || true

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
