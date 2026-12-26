import Kanlu
import SwiftUI

extension Color {
    /// 核心用的顏色
    init(argb: Int32) { self.init(hex: UInt32(bitPattern: argb) & 0xFFFFFF) }
}

/// 播報與設定頁的底：深色加兩團很淡的光
struct Night: View {
    var body: some View {
        ZStack {
            Hud.base
            RadialGradient(colors: [Color(hex: 0x6F838F, 0.4), .clear], center: UnitPoint(x: 0.15, y: 0.02), startRadius: 0, endRadius: 500)
            RadialGradient(colors: [Color(hex: 0x4A6068, 0.3), .clear], center: UnitPoint(x: 0.95, y: 0.62), startRadius: 0, endRadius: 460)
        }
        .ignoresSafeArea()
    }
}

extension View {
    /// 播報、設定與下一層各頁共用的底
    func night() -> some View { scrollContentBackground(.hidden).background { Night() } }
}

/// 平常只有圖案；點了換圖並伸長顯示名稱，過一會收回
struct ModePill: View {
    @EnvironmentObject private var model: Model
    @State private var open = false
    @State private var fold: Task<Void, Never>?

    var body: some View {
        let moto = model.settings.moto
        Button(action: change) {
            HStack(spacing: 8) {
                ZStack {
                    // 舊的車往前開走，新的車跟著開進來
                    Image(moto ? "mode_moto" : "mode_car").resizable().scaledToFit().frame(width: 26, height: 26).id(moto)
                        .transition(.asymmetric(insertion: .offset(x: -34), removal: .offset(x: 34)))
                }
                .frame(width: 28, height: 28).clipped()
                if open { Text(moto ? "機車模式" : "汽車模式").fontWeight(.semibold).fixedSize().transition(.opacity) }
            }
            .foregroundStyle(Hud.text)
        }
        .sensoryFeedback(.selection, trigger: moto)
        .accessibilityLabel(moto ? "機車模式" : "汽車模式")
        .accessibilityHint("點兩下切換")
        #if targetEnvironment(simulator) || DEMO
        .task { if UserDefaults.standard.bool(forKey: "pill") { try? await Task.sleep(for: .seconds(1)); withAnimation(.spring) { open = true } } }
        #endif
    }

    private func change() {
        withAnimation(.spring(duration: 0.45, bounce: 0.22)) {
            open = true
            model.app.setMoto(on: !model.settings.moto)
        }
        fold?.cancel()
        fold = Task {
            try? await Task.sleep(for: .seconds(1.8))
            if !Task.isCancelled { withAnimation(.spring(duration: 0.4, bounce: 0.15)) { open = false } }
        }
    }
}

/// 下一層的頁面
struct Sheet<Content: View>: View {
    let title: String
    @ViewBuilder var content: Content

    var body: some View {
        Form { Group { content }.listRowBackground(Hud.cell) }
            .night()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
    }
}

/// 名稱與小字說明
struct Named: View {
    let name: String
    var note = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).foregroundStyle(Hud.text)
            if !note.isEmpty { Text(note).font(.footnote).foregroundStyle(Hud.sub) }
        }
    }
}

struct Choice: View {
    let name: String
    var note = ""
    let options: [String]
    @Binding var pick: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Named(name: name, note: note)
            Picker(name, selection: $pick) { ForEach(options.indices, id: \.self) { Text(options[$0]).tag($0) } }.pickerStyle(.segmented).labelsHidden()
        }
        .padding(.vertical, 4)
    }
}

struct Switch: View {
    var icon: Sign?
    let name: String
    var note = ""
    @Binding var on: Bool

    var body: some View {
        Toggle(isOn: $on) {
            HStack(spacing: 12) {
                if let icon { SignTile(sign: icon) }
                Named(name: name, note: note)
            }
        }
        .tint(.green)
    }
}

/// 帶底色的圖示方塊
struct SignTile: View {
    let sign: Sign

    var body: some View {
        let color = Color(argb: sign.color)
        Image(sign.icon).resizable().scaledToFit().foregroundStyle(color).padding(8).frame(width: 40, height: 40)
            .background(color.opacity(0.18), in: .rect(cornerRadius: 12))
            .accessibilityHidden(true)
    }
}

struct Steps: View {
    let name: String
    let note: String
    let values: [Int]
    @Binding var value: Int
    let format: (Int) -> String

    var body: some View {
        Stepper(value: Binding(get: { values.firstIndex(of: value) ?? 0 }, set: { value = values[$0] }), in: 0...values.count - 1) {
            HStack {
                Named(name: name, note: note)
                Spacer(minLength: 8)
                Text(format(value)).monospacedDigit().foregroundStyle(Hud.sub).contentTransition(.numericText())
            }
        }
        .accessibilityValue(format(value))
    }
}

/// 單選清單的一列，選中的打勾；再點一次可以重聽
struct Option: View {
    let name: String
    var note = ""
    let on: Bool
    let act: () -> Void

    var body: some View {
        Button(action: act) {
            HStack {
                Named(name: name, note: note)
                Spacer()
                if on { Image(systemName: "checkmark").fontWeight(.semibold) }
            }
            .contentShape(.rect)
        }
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// 選單列：名稱與目前的設定
struct Row: View {
    let name: String
    var now = ""
    let to: Layer

    var body: some View {
        NavigationLink(value: to) { LabeledContent(name, value: now) }
    }
}

/// 數字在上、名稱在下的統計欄
struct Stats: View {
    let items: [(String, String)]
    var size: CGFloat = 27

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(items.indices, id: \.self) { i in
                VStack(alignment: .leading, spacing: 3) {
                    Text(items[i].0).font(Hud.figure(size)).foregroundStyle(Hud.text).lineLimit(1).minimumScaleFactor(0.6)
                    Text(items[i].1).font(.system(size: 13)).foregroundStyle(Hud.sub)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
            }
        }
    }
}

enum Say {
    static func day(_ ms: Int64) -> String {
        guard ms > 0 else { return "載入中" }
        let f = DateFormatter()
        f.timeZone = TimeZone(identifier: "Asia/Taipei")
        f.dateFormat = "M/d"
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    static func far(_ meters: Int) -> (String, String) { meters < 1000 ? ("\(meters / 10 * 10)", "公尺") : (String(format: "%.1f", Double(meters) / 1000), "公里") }
    static func join(_ parts: [String]) -> String { parts.filter { !$0.isEmpty }.joined(separator: "・") }
}
