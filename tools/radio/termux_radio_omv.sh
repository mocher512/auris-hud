#!/data/data/com.termux/files/usr/bin/bash
# One-tap Termux bridge: Radio K2401 -> OMV (Tailscale 100.97.90.54)
# Auto-discovers the radio's ADB port (5555) on phone hotspot (or remembers last IP).
# Usage:
#   r                  # auto-find radio IP (last known -> ip neigh -> fast hotspot /24 scan)
#   r 10.133.135.158   # explicit radio IP (also saved as last known)

set -u
trap 'echo ""; echo "Tunel zamknięty."; exit 0' INT TERM
OMV_HOST="100.97.90.54"
OMV_USER="root"
REMOTE_PORT="5556"
RADIO_ADB_PORT="5555"
LAST_IP_FILE="$HOME/.radio_last_ip"

probe_adb() {
    timeout 0.6 bash -c "</dev/tcp/$1/${RADIO_ADB_PORT}" 2>/dev/null
}

RADIO_IP="${1:-}"
SRC_NOTE=""

echo "========================================"
echo "  Auris HUD — Mostek Radio -> OMV"
echo "========================================"

if [ -n "$RADIO_IP" ]; then
    SRC_NOTE="podane ręcznie"
else
    # 1. Try last known working radio IP first (instant!)
    if [ -f "$LAST_IP_FILE" ]; then
        CAND="$(tr -d '[:space:]' < "$LAST_IP_FILE")"
        if [ -n "$CAND" ] && probe_adb "$CAND"; then
            RADIO_IP="$CAND"
            SRC_NOTE="zapamiętane IP"
        fi
    fi

    # 2. Try ARP / neighbor table (hotspot clients)
    if [ -z "$RADIO_IP" ]; then
        for ip in $(ip neigh 2>/dev/null | awk '{print $1}' | grep -E '^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)' | sort -u); do
            if probe_adb "$ip"; then
                RADIO_IP="$ip"
                SRC_NOTE="wykryto z tablicy ARP"
                break
            fi
        done
    fi

    # 3. Fast parallel /24 scan on hotspot interface (ap* / swlan* / wlan*)
    if [ -z "$RADIO_IP" ]; then
        AP_IP="$(ifconfig 2>/dev/null | awk '
            /^(ap|swlan|wlan)[0-9]*:/ { iface=$1 }
            iface != "" && /inet / {
                gsub("addr:","");
                if ($2 ~ /^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)/) { print $2; exit }
            }')"
        if [ -n "$AP_IP" ]; then
            SUBNET="$(echo "$AP_IP" | awk -F. '{print $1"."$2"."$3}')"
            echo "Szukam radia (port ${RADIO_ADB_PORT}) w sieci ${SUBNET}.0/24 ..."
            FOUND_TMP="$(mktemp)"
            for i in $(seq 1 254); do
                ip="${SUBNET}.${i}"
                [ "$ip" = "$AP_IP" ] && continue
                ( timeout 0.5 bash -c "</dev/tcp/${ip}/${RADIO_ADB_PORT}" 2>/dev/null && echo "$ip" >> "$FOUND_TMP" ) &
                if [ $((i % 40)) -eq 0 ]; then wait; fi
            done
            wait
            RADIO_IP="$(head -n 1 "$FOUND_TMP" 2>/dev/null || true)"
            rm -f "$FOUND_TMP"
            [ -n "$RADIO_IP" ] && SRC_NOTE="znaleziono w sieci ${SUBNET}.0/24"
        fi
    fi
fi

if [ -z "$RADIO_IP" ]; then
    if [ -f "$LAST_IP_FILE" ]; then
        RADIO_IP="$(tr -d '[:space:]' < "$LAST_IP_FILE")"
        echo "⚠ Nie wykryto radia — używam ostatniego znanego: ${RADIO_IP}:${RADIO_ADB_PORT}"
    else
        RADIO_IP="10.133.135.158"
        echo "⚠ Nie wykryto radia — używam domyślnego: ${RADIO_IP}:${RADIO_ADB_PORT}"
    fi
    echo "  (Jeśli radio ma inne IP, wpisz: r 10.x.y.z)"
else
    echo "$RADIO_IP" > "$LAST_IP_FILE"
    echo "✅ IP radia: ${RADIO_IP}:${RADIO_ADB_PORT} (${SRC_NOTE})"
fi

if probe_adb "$RADIO_IP"; then
    echo "✅ Radio odpowiada na porcie ADB ${RADIO_ADB_PORT}!"
else
    echo "⚠ Radio jeszcze nie odpowiada na ${RADIO_IP}:${RADIO_ADB_PORT}"
    echo "  (Sprawdź czy radio jest podpięte do hotspota lub podaj IP: r 10.x.y.z)"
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
