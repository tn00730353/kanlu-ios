import AVFAudio
import Kanlu
import SwiftUI

enum Page: Int { case drive, voice, settings }

/// Kotlin 核心與畫面之間的橋；核心有變化時請 SwiftUI 重畫
@MainActor final class Model: ObservableObject {
    static let shared = Model()

    @Published private var version = 0
    @Published var page = Page.drive
    @Published var path: [Layer] = []
    @Published var toast = ""
    private(set) var app: Driver!
    private let island = Island()
    /// 畫面看得到時不必讓動態島跳出來
    var visible = true

    private init() {
        app = Driver(changed: { [weak self] in MainActor.assumeIsolated { self?.refresh() } })
        #if targetEnvironment(simulator)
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
        #if targetEnvironment(simulator)
        if let demo = Demo.drive { return demo }
        #endif
        let e = engine
        return Drive(running: e.running, speed: e.speed.map { Int(truncating: $0) }, limit: Int(e.shownLimit), slow: Int(e.shownSlow), over: e.over,
                     meters: Int(e.info?.distanceMeters ?? 0), moto: settings.moto, place: e.place, placeAt: Double(e.placeAt) / 1000)
    }

    var info: CamInfo? {
        #if targetEnvironment(simulator)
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
            Root().environmentObject(model).preferredColorScheme(.dark).tint(Hud.accent)
        }
        .onChange(of: phase) { _, now in
            model.visible = now == .active
            if now == .active { model.wake() }
        }
    }
}

struct Root: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        ZStack(alignment: .bottom) {
            NavigationStack(path: $model.path) {
                Group {
                    switch model.page {
                    case .drive: DriveView()
                    case .voice: VoiceView()
                    case .settings: SettingsView()
                    }
                }
                .toolbar(.hidden, for: .navigationBar)
                .navigationDestination(for: Layer.self) { $0.view }
            }
            if model.page != .drive || !model.path.isEmpty {
                // 內容捲到底部導覽後方時淡出
                LinearGradient(colors: [Hud.base.opacity(0), Hud.base.opacity(0.5), Hud.base.opacity(0.88)], startPoint: .top, endPoint: .bottom)
                    .frame(height: 130).ignoresSafeArea().allowsHitTesting(false)
            }
            Dock().padding(.horizontal, 16).padding(.bottom, 4)
        }
        .overlay(alignment: .bottom) {
            if !model.toast.isEmpty {
                Text(model.toast).font(.system(size: 15, weight: .medium)).foregroundStyle(Hud.text).multilineTextAlignment(.center)
                    .padding(.horizontal, 18).padding(.vertical, 11).glassEffect(.regular, in: .capsule).padding(.horizontal, 24).padding(.bottom, 82)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .animation(.snappy, value: model.toast)
        .ignoresSafeArea(.keyboard)
    }
}

/// 底部導覽；偵測中旁邊分出停止鈕
private struct Dock: View {
    @EnvironmentObject private var model: Model
    @Namespace private var space

    var body: some View {
        let running = model.drive.running && model.page == .drive
        GlassEffectContainer(spacing: 20) {
            HStack(spacing: 12) {
                Segments(names: ["行駛", "播報", "設定"], pick: Binding(get: { model.page.rawValue }, set: go), height: 50, again: { model.path = [] })
                    .padding(4)
                    .pane(.capsule)
                    .glassEffectID("bar", in: space)
                if running {
                    Button { model.app.stop() } label: {
                        RoundedRectangle(cornerRadius: 5).fill(.white).frame(width: 20, height: 20).frame(width: 58, height: 58).contentShape(.circle)
                    }
                    .buttonStyle(.plain)
                    .pane(.circle, touch: true)
                    .glassEffectID("stop", in: space)
                    .accessibilityLabel("停止")
                }
            }
        }
        .animation(.spring(duration: 0.45, bounce: 0.2), value: running)
        .frame(maxWidth: 480)
    }

    private func go(_ i: Int) {
        withAnimation(.easeOut(duration: 0.22)) {
            model.path = []
            model.page = Page(rawValue: i) ?? .drive
        }
    }
}

/// 下一層的各頁
enum Layer: Hashable {
    case ahead, timing, over, pass, tones, kinds, manner, samples
    case auto, look, island, marked, roads, upcoming, access, about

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
        case .look: LookPage()
        case .island: IslandPage()
        case .marked: MarkedPage()
        case .roads: RoadsPage()
        case .upcoming: UpcomingPage()
        case .access: AccessPage()
        case .about: AboutPage()
        }
    }
}
