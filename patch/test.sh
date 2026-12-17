#!/usr/bin/env bash
# Usage (Git Bash): patch/test.sh   Tests the address matching on this computer, no phone needed.
set -euo pipefail
cd "$(dirname "$0")/.."
JB="tools/jdk/jdk-21.0.13.1+2/bin"; AJ=$(ls tools/platform/*/android.jar); W=work/test
rm -rf $W; mkdir -p $W/{stubs,fakes,main}
"$JB/javac" -cp "$AJ" -d $W/stubs $(find patch/stubs -name '*.java')
"$JB/javac" -cp "$AJ;$W/stubs" -d $W/main $(find patch/src -name '*.java')
"$JB/javac" -nowarn -XDenableSunApiLintControl -cp "$W/main;$W/stubs;$AJ" -d $W/fakes $(find patch/test -name '*.java') 2>&1 | grep -E 'error' -A3 || true
"$JB/java" -cp "$W/fakes;$W/main;$W/stubs;$AJ" FromAddressesTest
