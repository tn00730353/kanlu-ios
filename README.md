# 看路 iOS

- `shared/`：測速判斷、播報規則、速限與車道、圖資更新（Kotlin）。`scripts/sync_core.py` 由安卓版產生規則部分，不要直接改那幾個檔。
- `iosApp/`：SwiftUI 介面。需要 iOS 26 以上。

在 Actions 頁面手動執行「IPA」會編出未簽章的 IPA，下載後用 SideStore 安裝；安裝時選「保留擴充功能」（Keep App Extensions），動態島才會出現。執行「截圖」會在模擬器開各個畫面拍下來。

`scripts/icons.py`、`scripts/scooters.py` 產生圖示與機車車色的圖。

用 Xcode 直接裝到手機：手動執行「Xcode」會打包好編過核心的專案；解壓縮後打開 `iosApp/Kanlu.xcodeproj`，在 Kanlu 與 KualoWidget 兩個 target 選自己的 Team，再按執行。

在 Mac 上自己編未簽章的 IPA：裝好 Xcode 26 以上與 Homebrew，執行 `bash build_ipa.sh`，IPA 會放到桌面。

iPhone 做不到：跟著 Google Maps 自動開始要用「捷徑」的自動化、轉彎提示與浮動車速（iOS 不開放）、手環。
