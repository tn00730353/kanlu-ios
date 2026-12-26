import ActivityKit
import AppIntents
import Kanlu

/// 偵測中在動態島與鎖定畫面顯示車速、速限與前方測速點；停止偵測就收掉
@MainActor final class Island {
    static var allowed: Bool { ActivityAuthorizationInfo().areActivitiesEnabled }

    private var activity: Activity<DriveActivity>?
    private var last: DriveActivity.ContentState?
    private var sentAt = 0.0
    /// 已經展開提醒過的測速點
    private var told = ""
    private var wasOver = false
    private var refused = false

    init() {
        // 上次沒有正常結束時留下來的
        for old in Activity<DriveActivity>.activities { Task { await old.end(nil, dismissalPolicy: .immediate) } }
    }

    func update(_ model: Model) {
        let d = model.drive
        guard d.running, model.settings.island > 0 else {
            refused = false
            guard let gone = activity else { return }
            activity = nil
            last = nil
            Task { await gone.end(nil, dismissalPolicy: .immediate) }
            return
        }
        let info = model.info
        var s = DriveActivity.ContentState()
        s.title = info?.title ?? (model.engine.road == nil ? "" : AlertPlanner.companion.ROAD_TYPE)
        s.icon = info?.sign.icon ?? ""
        s.limit = d.limit
        s.slow = d.slow
        s.speed = d.speed
        s.meters = d.meters
        s.over = d.over
        s.road = d.place?.title ?? ""
        s.sound = model.settings.voice == 2 ? 0 : model.sounding ? 1 : -1
        if let info, d.meters == 0 { s.detail = info.distanceText }
        if info != nil, let next = model.engine.following.first { s.next = "接著 \(next.camera.sign.title)" }

        if activity == nil {
            guard !refused, Self.allowed else { return }
            do { activity = try Activity.request(attributes: DriveActivity(), content: content(s)) } catch {
                // 在背景不能自己開始，回到 App 再試
                refused = !model.visible
                Diary.shared.note(text: "動態島：\(error.localizedDescription)")
                return
            }
            last = s
            return
        }
        let now = ProcessInfo.processInfo.systemUptime
        let id = info?.id ?? ""
        let near = d.near && told != id
        let over = d.over && !wasOver
        wasOver = d.over
        // 內容沒變時偶爾更新，讓系統知道還在跑
        guard s != last && now - sentAt >= 0.9 || near || over || now - sentAt > 20 else { return }
        last = s
        sentAt = now
        var alert: AlertConfiguration?
        if near { told = id }
        if near || over, model.settings.island == 2, !model.visible {
            alert = AlertConfiguration(title: "\(d.over ? "超速" : s.title)", body: "\(s.limit > 0 ? "速限 \(s.limit)" : s.title)", sound: .named("silence.wav"))
        }
        let send = content(s), to = activity
        Task { await to?.update(send, alertConfiguration: alert) }
    }

    func comeBack() { refused = false }

    private func content(_ s: DriveActivity.ContentState) -> ActivityContent<DriveActivity.ContentState> { ActivityContent(state: s, staleDate: Date(timeIntervalSinceNow: 60)) }
}

struct StartIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "開始偵測"
    static let description = IntentDescription("開始偵測測速點。搭配「捷徑」的自動化，打開地圖時就會自動開始；先靜音，要出聲再點喇叭。")
    static var supportedModes: IntentModes { [.background, .foreground(.dynamic)] }

    @MainActor func perform() async throws -> some IntentResult {
        let app = Model.shared.app!
        // 沒有「一律允許」時，系統只准在畫面上開始定位
        if !app.always { try await continueInForeground(alwaysConfirm: false) }
        app.start(aloud: false)
        return .result()
    }
}

struct KualoShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StartIntent(), phrases: ["\(.applicationName)開始偵測", "開始\(.applicationName)"], shortTitle: "開始偵測", systemImageName: "location.fill")
        AppShortcut(intent: StopIntent(), phrases: ["\(.applicationName)停止偵測", "停止\(.applicationName)"], shortTitle: "停止偵測", systemImageName: "stop.fill")
    }
}
