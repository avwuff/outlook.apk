#!/usr/bin/env bash
# Usage (Git Bash): patch/sign.sh <aligned.apk> <out.apk>
# Signing values come from (first match wins) environment variables, ~/.gradle/gradle.properties,
# then patch/signing.properties - the same names and order as withings-sync. Fails if the key is not set up.
set -euo pipefail
IN=$(realpath "$1"); OUT=$(realpath -m "$2"); cd "$(dirname "$0")/.."
JB="$PWD/tools/jdk/jdk-21.0.13.1+2/bin"; BT=tools/build-tools/android-16
HOME_DIR=$(cygpath -u "$USERPROFILE")

prop() { # <property> <file>: value from a .properties file, with \x unescaped
  [ -f "$2" ] || return 0
  local k=${1//./\\.}
  { grep -E "^[[:space:]]*$k[[:space:]]*[=:]" "$2" || true; } | tail -1 | tr -d '\r' | sed -E 's/^[^=:]*[=:][[:space:]]*//; s/\\(.)/\1/g'
}
value() { # <property> <ENV_NAME>
  local v=${!2:-}
  [ -n "$v" ] || v=$(prop "$1" "$HOME_DIR/.gradle/gradle.properties")
  [ -n "$v" ] || v=$(prop "$1" patch/signing.properties)
  [ -n "$v" ] || { echo "Signing key is not configured: missing $1 (or $2). See \"Signing key\" in README.md." >&2; exit 1; }
  printf %s "$v"
}
KS=$(value withingsSync.keystore WITHINGS_SYNC_KEYSTORE)
KEY_ALIAS=$(value withingsSync.keyAlias WITHINGS_SYNC_KEY_ALIAS)
SIGN_KS_PASS=$(value withingsSync.keystorePassword WITHINGS_SYNC_KEYSTORE_PASSWORD)
SIGN_KEY_PASS=$(value withingsSync.keyPassword WITHINGS_SYNC_KEY_PASSWORD)
export SIGN_KS_PASS SIGN_KEY_PASS   # handed over through the environment, never on a command line
KS=${KS/#\~/$HOME_DIR}
[ -f "$KS" ] || { echo "Signing keystore was not found at $KS. See \"Signing key\" in README.md." >&2; exit 1; }

"$JB/java" -jar $BT/lib/apksigner.jar sign --ks "$(cygpath -m "$KS")" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:SIGN_KS_PASS --key-pass env:SIGN_KEY_PASS --v4-signing-enabled false \
  --out "$(cygpath -m "$OUT")" "$(cygpath -m "$IN")"
$BT/zipalign.exe -c -p 4 "$(cygpath -m "$OUT")"
"$JB/java" -jar $BT/lib/apksigner.jar verify --print-certs "$(cygpath -m "$OUT")" | grep -E 'DN|SHA-256'
echo "Signed: $OUT"
