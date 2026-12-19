#!/usr/bin/env bash
# Fast iteration for CODE-only changes (not resources, manifest or icon). Reuses the apktool output and the
# reassembled dexes from the last full build-av.sh, swaps every patched dex plus the helper into that output,
# then re-aligns and re-signs. Skips the ~6 minute apktool decode+rebuild.
#
#   patch/build.sh "<original.apk>"   # re-patch the code (disassemble + hooks + reassemble) -> work/build/classes*.dex
#   patch/rebuild-av-fast.sh          # swap those into the last Av apktool output and sign
#
# A full patch/build-av.sh must have run at least once before (so work/build/av_unsigned.apk exists). Run this
# only when resources/manifest/icon are unchanged; otherwise run build-av.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
PY=${PYTHON:-/c/Espressif/tools/python/python.exe}
export JAVA_HOME="$(cygpath -m "$PWD/tools/jdk/jdk-21.0.13.1+2")"; JB="$JAVA_HOME/bin"
BT=tools/build-tools/android-16; W=work/build
APK=${1:-$(ls -t com.microsoft.office.outlook_*arm64-v8a*.apk 2>/dev/null | head -1)}
ABI=$(unzip -l "$APK" | grep -oE "lib/[^/]+" | sort -u | cut -d/ -f2 | paste -sd+); OUT=AvOutlook-$ABI.apk
BASE=work/av_unsigned_base.apk   # the last apktool output, saved by build-av.sh outside work/build
[ -f "$BASE" ] || { echo "run patch/build-av.sh once first (need $BASE)"; exit 1; }
[ -f $W/classes.dex -o -n "$(ls $W/classes*.dex 2>/dev/null)" ] || { echo "run patch/build.sh first (need freshly patched dexes in $W)"; exit 1; }

SUBS=(); for d in $W/classes*.dex; do SUBS+=("$(basename "$d")=$d"); done
SUBS+=("classes13.dex=$W/helper/classes.dex")
"$PY" -I patch/repack.py "$BASE" $W/av_fast_unaligned.apk "${SUBS[@]}"
$BT/zipalign.exe -f -p 4 $W/av_fast_unaligned.apk $W/av_fast_aligned.apk
bash patch/sign.sh $W/av_fast_aligned.apk "$OUT"
echo "DONE (fast): $OUT"
