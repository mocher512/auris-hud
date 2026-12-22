#!/usr/bin/env bash
# Lightweight Linux APK build & sign script (aapt + javac --release 8 + d8 + zipalign + apksigner, NO Gradle).
# Usage:
#   AURISHUD_KS_PASS='...' bash tools/build.sh
#   bash tools/build.sh                 # reads /root/.aurishud/aurishud.jks + /root/.aurishud/pass if present
#   bash tools/build.sh --unsigned      # compile + dex + zipalign only (smoke test without keystore)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-/opt/android-sdk}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)"
JAR="$SDK/platforms/android-33/android.jar"

if [[ -z "$BT" || ! -x "$BT/aapt" || ! -x "$BT/d8" ]]; then
    echo "ERROR: Android build-tools not found under $SDK/build-tools" >&2
    exit 1
fi
if [[ ! -f "$JAR" ]]; then
    echo "ERROR: android.jar not found at $JAR" >&2
    exit 1
fi

UNSIGNED_ONLY=0
if [[ "${1:-}" == "--unsigned" ]]; then
    UNSIGNED_ONLY=1
fi

B="$ROOT/build"
rm -rf "$B/gen" "$B/obj" "$B/dex" "$B/unsigned.apk" "$B/aligned.apk" "$B/classes.jar"
mkdir -p "$B/gen" "$B/obj" "$B/dex"

"$BT/aapt" package -f -m \
    -J "$B/gen" \
    -M "$ROOT/AndroidManifest.xml" \
    -S "$ROOT/res" \
    -I "$JAR" \
    -F "$B/unsigned.apk"

mapfile -t SRCS < <(find "$ROOT/src" "$B/gen" -name '*.java' | sort)
javac -encoding UTF-8 --release 8 -Xlint:none -cp "$JAR" -d "$B/obj" "${SRCS[@]}"

jar cf "$B/classes.jar" -C "$B/obj" .
"$BT/d8" --release --min-api 26 --lib "$JAR" --output "$B/dex" "$B/classes.jar"

(cd "$B/dex" && "$BT/aapt" add "$B/unsigned.apk" classes.dex >/dev/null)
"$BT/zipalign" -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"

if [[ "$UNSIGNED_ONLY" -eq 1 ]]; then
    echo "OK (unsigned) -> $B/aligned.apk ($(stat -c%s "$B/aligned.apk") bytes)"
    exit 0
fi

KS="${AURISHUD_KS:-}"
if [[ -z "$KS" ]]; then
    if [[ -f /root/.aurishud/aurishud.jks ]]; then
        KS="/root/.aurishud/aurishud.jks"
    elif [[ -f "$ROOT/aurishud.jks" ]]; then
        KS="$ROOT/aurishud.jks"
    else
        echo "ERROR: Keystore not found (set AURISHUD_KS or place /root/.aurishud/aurishud.jks)" >&2
        exit 1
    fi
fi

KS_PASS="${AURISHUD_KS_PASS:-}"
if [[ -z "$KS_PASS" && -f /root/.aurishud/pass ]]; then
    KS_PASS="$(tr -d '\r\n' < /root/.aurishud/pass)"
fi
if [[ -z "$KS_PASS" ]]; then
    echo "ERROR: Keystore password not set (set AURISHUD_KS_PASS or /root/.aurishud/pass)" >&2
    exit 1
fi

OUT="$ROOT/AurisHUD.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --out "$OUT" "$B/aligned.apk"
"$BT/apksigner" verify "$OUT"
echo "OK -> $OUT ($(stat -c%s "$OUT") bytes)"
