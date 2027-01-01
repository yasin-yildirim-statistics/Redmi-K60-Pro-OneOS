#!/bin/sh
# Build switcher/assets/OneOSLosCompat.jar containing:
# 1. android/net/NetworkPolicyManager$AllowedTransportsCallback.class (ONLY the inner interface,
#    never NetworkPolicyManager itself) so borrowed LineageOS 24 ConnectivityService resolves it.
# 2. com/oneos/los/PatchConnectivity.class — on-device DEX patcher that NOPs LineageOS-only
#    NetworkPolicyManager calls in /apex/com.android.tethering/javalib/service-connectivity.jar.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="${1:-$ROOT/switcher/assets/OneOSLosCompat.jar}"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

javac -source 8 -target 8 -d "$TMP" \
    "$ROOT/switcher/overlays/los_compat/android/net/NetworkPolicyManager.java" \
    "$ROOT/switcher/overlays/los_compat/com/oneos/los/PatchConnectivity.java"

D8=""
for p in "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/build-tools"/*/d8; do
    [ -x "$p" ] && D8="$p"
done
[ -n "$D8" ] || D8=$(command -v d8 || true)
[ -n "$D8" ] || { echo "d8 not found in ANDROID_HOME/build-tools or PATH" >&2; exit 1; }

"$D8" --min-api 33 --classpath "$TMP" --output "$OUT" \
    "$TMP/android/net/NetworkPolicyManager\$AllowedTransportsCallback.class" \
    "$TMP/com/oneos/los/PatchConnectivity.class"
echo "Built $OUT ($(wc -c < "$OUT") bytes)"
