#!/usr/bin/env bash
# Run in a disposable checkout before assembleDebug. Preserve the installed app and its data.
set -euo pipefail
cd "$(dirname "$0")/.."
grep -Fq 'applicationId = "com.suncli.lianyu"' app/build.gradle.kts
sed -i 's/applicationId = "com.suncli.lianyu"/applicationId = "com.suncli.lianyu.capturetest"/' app/build.gradle.kts
sed -i 's/恋语军师/恋语识别测试/g' app/src/main/res/values/strings.xml
