import AVFAudio
import Kanlu
import SwiftUI

enum Page: Int { case drive, voice, settings }

/// 目前在哪一頁。和 [Model] 分開，切頁時才不會每一頁都重算
@MainActor final class Route: ObservableObject {
    @Published var page = Page.drive
    /// 三個分頁各自走到哪一層
    @Published var paths: [Page: [Layer]] = [:]
}

/// Kotlin 核心與畫面之間的橋；核心有變化時請 SwiftUI 重畫
@MainActor final class Model: ObservableObject {
    static let shared = Model()

    @Published private var version = 0
    let route = Route()
    var page: Page {
        get { route.page }
        set { route.page = newValue }
    }
    var path: [Layer] {
        get { route.paths[page] ?? [] }
        set { route.paths[page] = newValue }
    }
    @Published var toast = ""
    private(set) var app: Driver!
    private let island = Island()
    /// 畫面看得到時不必讓動態島跳出來
    var visible = true

    private init() {
        app = Driver(changed: { [weak self] in MainActor.assumeIsolated { self?.refresh() } })
        #if targetEnvironment(simulator) || DEMO
        Demo.setUp(self)
        #endif
    }

    var engine: Engine { app.engine }
    var data: MapData { app.data }
    var settings: Options { Options.shared }

    private func refresh() {
        // 核心還在建立時就會先通知一次
        guard app != nil else { return }
        version &+= 1
        island.update(self)
    }

    func wake() {
        island.comeBack()
        app.resume()
        refresh()
    }

    var sounding: Bool {
        #if targetEnvironment(simulator) || DEMO
        if Demo.drive != nil { return !UserDefaults.standard.bool(forKey: "quiet") }
        #endif
        return app.sounding
    }

    func switchSound() {
        app.toggleSound()
        say(app.sounding ? "已打開聲音" : "這一趟靜音")
    }

    /// 改了設定之後重畫
    func touch(_ change: () -> Void) {
        change()
        refresh()
    }

    func number(_ get: @escaping () -> Int32, _ set: @escaping (Int32) -> Void) -> Binding<Int> {
        Binding(get: { Int(get()) }, set: { v in self.touch { set(Int32(v)) } })
    }

    func flag(_ get: @escaping () -> Bool, _ set: @escaping (Bool) -> Void) -> Binding<Bool> {
        Binding(get: get, set: { v in self.touch { set(v) } })
    }

    /// 試聽；手機音量太小時提醒一聲，不去更動它
    func listen(_ clips: [String]) {
        let level = Int((AVAudioSession.sharedInstance().outputVolume * 100).rounded())
        if level == 0 { say("手機音量為 0") } else if level < 60 { say("手機音量只有 \(level)%，建議調大") }
        app.listen(clips: clips)
    }

    func say(_ text: String) {
        toast = text
        Task {
            try? await Task.sleep(for: .seconds(2.4))
            if toast == text { toast = "" }
        }
    }

    /// 給畫面用的即時狀態
    var drive: Drive {
        #if targetEnvironment(simulator) || DEMO
        if let demo = Demo.drive { return demo }
        #endif
        let e = engine
        return Drive(running: e.running, speed: e.speed.map { Int(truncating: $0) }, limit: Int(e.shownLimit), slow: Int(e.shownSlow), over: e.over,
                     meters: Int(e.info?.distanceMeters ?? 0), moto: settings.moto, place: e.place, placeAt: Double(e.placeAt) / 1000)
    }

    var info: CamInfo? {
        #if targetEnvironment(simulator) || DEMO
        if Demo.drive != nil { return Demo.info }
        #endif
        return engine.info
    }
}

@main struct KualoApp: SwiftUI.App {
    @StateObject private var model = Model.shared
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Root().environmentObject(model).environmentObject(model.route).preferredColorScheme(.dark)
        }
        .onChange(of: phase) { _, now in
            model.visible = now == .active
            if now == .active { model.wake() }
        }
    }
}

struct Root: View {
    @EnvironmentObject private var model: Model
    @EnvironmentObject private var route: Route

    var body: some View {
        TabView(selection: $route.page) {
            Tab("行駛", systemImage: "gauge.with.dots.needle.67percent", value: Page.drive) { stack(.drive) { DriveView() } }
            Tab("播報", systemImage: "speaker.wave.2.fill", value: Page.voice) { stack(.voice) { VoiceView() } }
            Tab("設定", systemImage: "gearshape.fill", value: Page.settings) { stack(.settings) { SettingsView() } }
        }
        .tint(Color(hex: DriveView.tones[min(max(Int(model.settings.color), 0), DriveView.tones.count - 1)]))
        .overlay(alignment: .bottom) {
            if !model.toast.isEmpty {
                Text(model.toast).font(.system(size: 15, weight: .medium)).foregroundStyle(Hud.text).multilineTextAlignment(.center)
                    .padding(.horizontal, 18).padding(.vertical, 11).glassEffect(.regular, in: .capsule).padding(.horizontal, 24).padding(.bottom, 72)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .animation(.snappy, value: model.toast)
    }

    private func stack(_ page: Page, @ViewBuilder _ root: () -> some View) -> some View {
        NavigationStack(path: Binding(get: { route.paths[page] ?? [] }, set: { route.paths[page] = $0 })) {
            root().navigationDestination(for: Layer.self) { $0.view }
        }
    }
}

/// 下一層的各頁
enum Layer: Hashable {
    case ahead, timing, over, pass, tones, kinds, manner, samples
    case auto, island, marked, roads, upcoming, access, about

    @MainActor @ViewBuilder var view: some View {
        switch self {
        case .ahead: AheadPage()
        case .timing: TimingPage()
        case .over: OverPage()
        case .pass: PassPage()
        case .tones: TonesPage()
        case .kinds: KindsPage()
        case .manner: MannerPage()
        case .samples: SamplesPage()
        case .auto: AutoPage()
        case .island: IslandPage()
        case .marked: MarkedPage()
        case .roads: RoadsPage()
        case .upcoming: UpcomingPage()
        case .access: AccessPage()
        case .about: AboutPage()
        }
    }
}
