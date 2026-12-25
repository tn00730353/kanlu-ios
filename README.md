# 看路 iOS

- `shared/`：測速判斷、播報規則、速限與車道、圖資更新（Kotlin）。`scripts/sync_core.py` 由安卓版產生規則部分，不要直接改那幾個檔。
- `iosApp/`：SwiftUI 介面。需要 iOS 26 以上。

推到 `main` 後由 GitHub Actions 編出未簽章的 IPA，在 Actions 頁面下載，用 SideStore 安裝。

在 Mac 上自己編：裝 Xcode、JDK 21、XcodeGen，執行 `./gradlew :shared:linkReleaseFrameworkIosArm64`，再到 `iosApp` 執行 `xcodegen`，用 Xcode 打開。

第一版沒有：跟著 Google Maps 自動開始、轉彎提示、浮動車速（iOS 不開放）、手環、動態島、自訂測速點。
