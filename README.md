# 看路 iOS

- `shared/`：測速判斷、播報規則、速限與車道、圖資更新（Kotlin）。`scripts/sync_core.py` 由安卓版產生規則部分，不要直接改那幾個檔。
- `iosApp/`：SwiftUI 介面。需要 iOS 26 以上。

在 Actions 頁面手動執行「IPA」會編出未簽章的 IPA，下載後用 SideStore 安裝。

在 Mac 上自己編：裝好 Xcode 26 以上與 Homebrew，執行 `bash build_ipa.sh`，IPA 會放到桌面。

第一版沒有：跟著 Google Maps 自動開始、轉彎提示、浮動車速（iOS 不開放）、手環、動態島、自訂測速點。
