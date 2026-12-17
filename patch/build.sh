#!/usr/bin/env bash
# Usage (Git Bash): patch/build.sh ["<original.apk>"]   ->  outlook-from-patched-<abi>.apk
# Without an argument it uses the newest arm64-v8a original in the project folder. See UPDATING.md.
set -euo pipefail
cd "$(dirname "$0")/.."
PY=${PYTHON:-/c/Espressif/tools/python/python.exe}
export JAVA_HOME="$(cygpath -m "$PWD/tools/jdk/jdk-21.0.13.1+2")"; JB="$JAVA_HOME/bin"
BT=tools/build-tools/android-16; AJ=$(ls tools/platform/*/android.jar); W=work/build
MS_CERT=b925136f3ea7c0a1951690a1ab313910da81f40994a85342ec622888f1287051   # Microsoft's Outlook signing certificate
step() { echo; echo "== $*"; }
die() { echo "STOPPED: $*" >&2; exit 1; }

APK=${1:-$(ls -t com.microsoft.office.outlook_*arm64-v8a*.apk 2>/dev/null | head -1)}
[ -f "$APK" ] || die "original APK not found: '${APK:-no arm64-v8a APK in this folder}'"
step "1/6 Checking $APK"
"$JB/java" -jar $BT/lib/apksigner.jar verify --print-certs "$APK" > work/cert.txt 2>&1 || die "the APK's signature is invalid, or this is a bundle rather than a plain APK"
grep -q "$MS_CERT" work/cert.txt || die "this APK is not signed by Microsoft; do not use it"
ABI=$(unzip -l "$APK" | grep -oE "lib/[^/]+" | sort -u | cut -d/ -f2 | paste -sd+); OUT=outlook-from-patched-$ABI.apk
$BT/aapt2.exe dump badging "$APK" | sed -nE "s/^package:.*versionCode='([^']*)' versionName='([^']*)'.*/Outlook \2 (code \1), $ABI, signed by Microsoft/p"
FOUND=$("$PY" patch/find_dex.py "$APK" | tr -d '\r') || die "Outlook's code has changed; see \"If the build stops\" in UPDATING.md"
DEX=${FOUND%|*}; NEW=${FOUND#*|}
echo "Code files to patch: $DEX; adding classes$NEW.dex"
dexfile() { [ "$1" = 1 ] && echo classes.dex || echo "classes$1.dex"; }

step "2/6 Disassembling"
rm -rf $W; mkdir -p $W/{dex,smali,classes,stubs,tool,helper}
"$JB/javac" -cp "tools/smali/*" -d $W/tool patch/buildtool/DexTool.java
DT() { "$JB/java" -Xmx6g -cp "tools/smali/*;$W/tool" DexTool "$@"; }
for n in $DEX; do unzip -q "$APK" "$(dexfile $n)" -d $W/dex; DT dis $W/dex/$(dexfile $n) $W/smali/c$n; done

step "3/6 Applying hooks"
"$PY" patch/apply_hooks.py $W/smali || die "Outlook's code has changed; see \"If the build stops\" in UPDATING.md"

step "4/6 Reassembling (the slow part, about 2 minutes per file)"
SUBS=()
for n in $DEX; do DT asm $W/smali/c$n $W/$(dexfile $n); SUBS+=("$(dexfile $n)=$W/$(dexfile $n)"); done

step "5/6 Compiling the helper class"
"$JB/javac" --release 11 -cp "$AJ" -d $W/stubs $(find patch/stubs -name '*.java')
"$JB/javac" --release 11 -cp "$AJ;$W/stubs" -d $W/classes $(find patch/src -name '*.java')
"$JB/java" -cp $BT/lib/d8.jar com.android.tools.r8.D8 --release --min-api 29 --lib "$AJ" --classpath $W/stubs --output $W/helper $(find $W/classes -name '*.class')

step "6/6 Packaging and signing"
"$PY" -I patch/repack.py "$APK" $W/unaligned.apk "${SUBS[@]}" classes$NEW.dex=$W/helper/classes.dex
$BT/zipalign.exe -f -p 4 $W/unaligned.apk $W/aligned.apk
bash patch/sign.sh $W/aligned.apk "$OUT"
echo; echo "DONE: $OUT"
