#!/bin/sh
# Build switcher/assets/OneOSLosCompat.jar containing ONLY
# android/net/NetworkPolicyManager$AllowedTransportsCallback.class
# so LineageOS 24's borrowed com.android.tethering APEX (service-connectivity.jar)
# resolves cleanly inside guests whose framework.jar predates that callback.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="${1:-$ROOT/switcher/assets/OneOSLosCompat.jar}"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

javac -source 8 -target 8 -d "$TMP" \
    "$ROOT/switcher/overlays/los_compat/android/net/NetworkPolicyManager.java"

D8=""
for p in "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/build-tools"/*/d8; do
    [ -x "$p" ] && D8="$p"
done
[ -n "$D8" ] || D8=$(command -v d8 || true)
[ -n "$D8" ] || { echo "d8 not found in ANDROID_HOME/build-tools or PATH" >&2; exit 1; }

"$D8" --min-api 33 --classpath "$TMP" --output "$OUT" \
    "$TMP/android/net/NetworkPolicyManager\$AllowedTransportsCallback.class"
echo "Built $OUT ($(wc -c < "$OUT") bytes)"
