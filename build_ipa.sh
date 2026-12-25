#!/bin/bash
# 在 Mac 上編出未簽章的 IPA，放到桌面。用法：bash build_ipa.sh
set -euo pipefail
cd "$(dirname "$0")"
stop() { echo; echo "✗ $1"; exit 1; }
[ "$(uname)" = Darwin ] || stop "要在 Mac 上執行"
xcodebuild -version >/dev/null 2>&1 || stop "先從 App Store 安裝 Xcode，打開一次讓它裝完元件。裝好仍出現這行，執行：sudo xcode-select -s /Applications/Xcode.app"
SDK=$(xcrun --sdk iphoneos --show-sdk-version 2>/dev/null) || stop "Xcode 還沒裝 iOS 元件：打開 Xcode → Settings → Components"
[ "${SDK%%.*}" -ge 26 ] || stop "Xcode 太舊（iOS SDK $SDK），需要 Xcode 26 以上"
command -v brew >/dev/null || stop "先安裝 Homebrew：https://brew.sh"
command -v xcodegen >/dev/null || brew install xcodegen
[ -d "$(brew --prefix)/opt/openjdk@21" ] || brew install openjdk@21
export JAVA_HOME="$(brew --prefix)/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"

echo "1/2 編譯核心（第一次要下載工具，比較久）"
bash ./gradlew :shared:linkReleaseFrameworkIosArm64
echo "2/2 編譯 App"
cd iosApp
xcodegen generate
LOG="$PWD/build/xcode.log"; mkdir -p build
xcodebuild -project Kanlu.xcodeproj -scheme Kanlu -configuration Release -sdk iphoneos -derivedDataPath build/out \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build > "$LOG" 2>&1 || {
  grep -E "error:" "$LOG" | sort -u | head -40; cp "$LOG" ~/Desktop/kanlu-error.txt; stop "編譯失敗，把桌面的 kanlu-error.txt 傳給我"; }
W=$(mktemp -d); mkdir "$W/Payload"
cp -R build/out/Build/Products/Release-iphoneos/Kualo.app "$W/Payload/"
(cd "$W" && zip -qry Kualo.ipa Payload)
mv "$W/Kualo.ipa" ~/Desktop/Kualo.ipa
echo; echo "✓ 完成：桌面的 Kualo.ipa"
