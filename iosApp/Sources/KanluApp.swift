import Kanlu
import SwiftUI

/// Kotlin 核心與畫面之間的橋；核心有變化時請 SwiftUI 重畫
@MainActor final class Model: ObservableObject {
    @Published private var version = 0
    private(set) var app: Driver!

    init() {
        app = Driver(changed: { [weak self] in
            MainActor.assumeIsolated { self?.version &+= 1 }
        })
    }

    var engine: Engine { app.engine }
    var data: MapData { app.data }
    var settings: Options { Options.shared }

    /// 改了設定之後重畫
    func touch(_ change: () -> Void) {
        change()
        version &+= 1
    }

    func number(_ get: @escaping () -> Int32, _ set: @escaping (Int32) -> Void) -> Binding<Int> {
        Binding(get: { Int(get()) }, set: { v in self.touch { set(Int32(v)) } })
    }

    /// 目前模式（汽車或機車）的播報選項
    func alert<T>(_ get: @escaping (AlertOptions) -> T, _ set: @escaping (AlertOptions, T) -> AlertOptions) -> Binding<T> {
        Binding(get: { get(self.settings.alerts) }, set: { v in self.touch { self.settings.alerts = set(self.settings.alerts, v) } })
    }
}

@main struct KanluApp: SwiftUI.App {
    @StateObject private var model = Model()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            TabView {
                Tab("測速", systemImage: "gauge.with.dots.needle.67percent") { DriveView() }
                Tab("播報", systemImage: "speaker.wave.2") { AlertView() }
                Tab("設定", systemImage: "slider.horizontal.3") { SettingsView() }
            }
            .environmentObject(model)
            .preferredColorScheme(.dark)
            .tint(Color(argb: Sign.fixed.color))
        }
        .onChange(of: phase) { _, now in if now == .active { model.app.resume() } }
    }
}

extension Color {
    init(argb: Int32) {
        let v = UInt32(bitPattern: argb)
        self.init(red: Double(v >> 16 & 255) / 255, green: Double(v >> 8 & 255) / 255, blue: Double(v & 255) / 255)
    }
}

/// 深色底加幾道光，玻璃才看得出折射
struct Night: View {
    var alarm = false

    var body: some View {
        MeshGradient(width: 3, height: 4, points: [
            [0, 0], [0.5, 0], [1, 0], [0, 0.35], [0.6, 0.3], [1, 0.38],
            [0, 0.68], [0.42, 0.62], [1, 0.72], [0, 1], [0.5, 1], [1, 1]
        ], colors: alarm
            ? [.black, .init(red: 0.22, green: 0.02, blue: 0.04), .black, .black, .init(red: 0.3, green: 0.03, blue: 0.06), .black,
               .init(red: 0.55, green: 0.06, blue: 0.1), .init(red: 0.72, green: 0.12, blue: 0.16), .init(red: 0.4, green: 0.05, blue: 0.12), .black, .init(red: 0.2, green: 0.02, blue: 0.05), .black]
            : [.black, .init(red: 0.05, green: 0.12, blue: 0.2), .black, .init(red: 0.03, green: 0.08, blue: 0.14), .black, .init(red: 0.02, green: 0.07, blue: 0.1),
               .init(red: 0.08, green: 0.3, blue: 0.46), .init(red: 0.12, green: 0.42, blue: 0.68), .init(red: 0.05, green: 0.3, blue: 0.32), .black, .init(red: 0.03, green: 0.14, blue: 0.16), .black])
            .ignoresSafeArea()
            .animation(.easeInOut(duration: 0.6), value: alarm)
    }
}
