#!/usr/bin/env bash
# Usage (Git Bash): patch/build-av.sh ["<original.apk>"] ["<badge.png>"]
# Builds "Av Outlook" — the From-address patch + broker-off, renamed so it installs beside the real Outlook.
# Without arguments it uses the newest arm64-v8a original and work/av_badge.png. See UPDATING.md.
set -euo pipefail
cd "$(dirname "$0")/.."
PY=${PYTHON:-/c/Espressif/tools/python/python.exe}
export JAVA_HOME="$(cygpath -m "$PWD/tools/jdk/jdk-21.0.13.1+2")"; JB="$JAVA_HOME/bin"
BT=tools/build-tools/android-16; APKTOOL=tools/dl/apktool_3.0.3.jar; W=work/build
PKG=net.avbrand.avoutlook.mailer; LABEL="Av Outlook"
die() { echo "STOPPED: $*" >&2; exit 1; }

APK=${1:-$(ls -t com.microsoft.office.outlook_*arm64-v8a*.apk 2>/dev/null | head -1)}
BADGE=${2:-work/av_badge.png}
[ -f "$APK" ] || die "original APK not found: '${APK:-no arm64-v8a APK in this folder}'"
[ -f "$BADGE" ] || die "icon overlay not found: $BADGE"
ABI=$(unzip -l "$APK" | grep -oE "lib/[^/]+" | sort -u | cut -d/ -f2 | paste -sd+); OUT=AvOutlook-$ABI.apk

echo "== 1/5 Patching the code (runs the normal build; leaves the patched dexes in $W)"
bash patch/build.sh "$APK"

echo "== 2/5 Decoding resources for the rename (about 3 minutes)"
AV=work/av; rm -rf $AV
"$JB/java" -jar $APKTOOL d -s -f -o $AV "$APK" >/dev/null

echo "== 3/5 Renaming package, authorities, account type, label and icon"
"$PY" -I patch/av_resources.py $AV "$PKG" "$LABEL" "$BADGE"
cp $W/classes*.dex $AV/                      # every dex build.sh patched (set chosen by find_dex)
cp $W/helper/classes.dex $AV/classes13.dex
# No dex string edits: every authority Av owns is built from getPackageName() at runtime, so it follows the
# manifest rename on its own. The only hard-coded authority is cloudswitcher, which Outlook merely queries in
# another app; renaming it in the manifest's <queries> only (not here) just stops that cross-app lookup.

echo "== 4/5 Rebuilding resources (about 3 minutes)"
"$JB/java" -jar $APKTOOL b $AV -o $W/av_unsigned.apk >/dev/null
cp $W/av_unsigned.apk work/av_unsigned_base.apk   # kept outside work/build (which build.sh wipes) for rebuild-av-fast.sh
$BT/zipalign.exe -f -p 4 $W/av_unsigned.apk $W/av_aligned.apk

echo "== 5/5 Signing"
bash patch/sign.sh $W/av_aligned.apk "$OUT"
echo; echo "DONE: $OUT  (package $PKG, label \"$LABEL\")"
