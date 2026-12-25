#!/bin/bash
# 沒有 Mac 時先檢查 iPhone 端的 Kotlin 編不編得過
cd "$(dirname "$0")/.."; N=$(ls -d ~/.konan/kotlin-native-prebuilt-* | tail -1); C=(shared/src/commonMain/kotlin/kanlu/*.kt); X=(); for f in "${C[@]}"; do X+=("-Xcommon-sources=$PWD/$f"); done
O=$(mktemp -d); "$N/bin/konanc" -target ios_arm64 -produce library -o "$O/k.klib" -opt-in=kotlinx.cinterop.ExperimentalForeignApi -Xexpect-actual-classes -Xmulti-platform "${X[@]}" "${C[@]}" shared/src/iosMain/kotlin/kanlu/*.kt; E=$?; rm -r "${O:?}"; exit $E
