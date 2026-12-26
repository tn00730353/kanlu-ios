import ActivityKit
import AppIntents

/// 動態島與鎖定畫面上的內容
struct DriveActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// 測速點種類；沒有測速點時為空
        var title = ""
        var icon = ""
        /// 前方測速點或目前路段的速限，0 表示不知道
        var limit = 0
        /// 慢車道另訂的速限
        var slow = 0
        var speed: Int?
        /// 到測速點的公尺數，沒有時為 0
        var meters = 0
        var over = false
        var road = ""
        /// 區間均速等不是公尺數的說明
        var detail = ""
        /// 接在後面的另一處
        var next = ""

        /// 1 有聲音、-1 靜音中、0 播報方式設成靜音，不顯示開關
        var sound = 0

        var near: Bool { (1...300).contains(meters) }
    }
}

struct SoundIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "開關聲音"
    static let description = IntentDescription("打開或關閉這一趟的播報聲音。")

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGET
        Model.shared.app.toggleSound()
        #endif
        return .result()
    }
}

struct StopIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "停止偵測"
    static let description = IntentDescription("停止測速點偵測，並關閉定位。")

    @MainActor func perform() async throws -> some IntentResult {
        #if !WIDGET
        Model.shared.app.stop()
        #endif
        return .result()
    }
}
