import Kanlu
import SwiftUI

extension Color {
    /// 核心用的顏色
    init(argb: Int32) { self.init(hex: UInt32(bitPattern: argb) & 0xFFFFFF) }
}

extension View {
    /// 真正的玻璃，折射後面的畫面；濃淡照「畫面」裡的設定
    @MainActor func pane(_ shape: some Shape, touch: Bool = false) -> some View {
        let kind = Options.shared.glass
        let base: Glass = kind == 0 ? .clear : kind == 1 ? .regular : .regular.tint(Hud.base.opacity(0.6))
        return glassEffect(touch ? base.interactive() : base, in: shape)
    }

    /// 列表裡的一格：很淡的玻璃片與亮邊。整頁都用真玻璃會拖慢捲動
    func tile(_ shape: some InsettableShape) -> some View {
        background {
            shape.fill(LinearGradient(colors: [.white.opacity(0.09), .white.opacity(0.045)], startPoint: .topLeading, endPoint: .bottomTrailing))
                .overlay { shape.strokeBorder(LinearGradient(colors: [.white.opacity(0.42), .white.opacity(0.12), .white.opacity(0.08), .white.opacity(0.2)], startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 0.8) }
        }
    }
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

/// 按下時稍微縮小
struct Press: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.96 : 1).opacity(configuration.isPressed ? 0.82 : 1).animation(.snappy(duration: 0.18), value: configuration.isPressed)
    }
}

/// 固定在上方的標題，與汽車、機車切換
struct Header<Note: View>: View {
    let title: String
    var pill = true
    @ViewBuilder var note: Note

    var body: some View {
        HStack(spacing: 12) {
            Text(title).font(.system(size: 28, weight: .bold)).foregroundStyle(Hud.text)
            note
            Spacer(minLength: 0)
            if pill { ModePill() }
        }
        .frame(height: 56)
        .padding(.leading, 20).padding(.trailing, 16)
    }
}

/// 平常只有圖案；點了換圖並伸長顯示名稱，過一會收回
struct ModePill: View {
    @EnvironmentObject private var model: Model
    @State private var open = false
    @State private var fold: Task<Void, Never>?

    var body: some View {
        let moto = model.settings.moto
        let ride = Ride.companion.at(i: model.settings.ride)
        Button(action: change) {
            HStack(spacing: 10) {
                ZStack {
                    // 舊的車往前開走，新的車跟著開進來
                    Image(moto ? ride.icon : "mode_car").resizable().scaledToFit().frame(width: 45, height: 30).id(moto)
                        .transition(.asymmetric(insertion: .offset(x: -90), removal: .offset(x: 130)))
                }
                .frame(width: 45)
                if open { Text(moto ? "機車模式" : "汽車模式").font(.system(size: 16, weight: .bold)).foregroundStyle(Hud.text).fixedSize().transition(.opacity) }
            }
            .padding(.leading, 10).padding(.trailing, open ? 16 : 10).frame(height: 48)
            .background(.white.opacity(0.14), in: .capsule)
            .clipShape(.capsule)
            .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .sensoryFeedback(.selection, trigger: moto)
        .accessibilityLabel(moto ? "機車模式" : "汽車模式")
        .accessibilityHint("點兩下切換")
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

/// 分段切換；也可左右拖曳
struct Segments: View {
    let names: [String]
    @Binding var pick: Int
    var height: CGFloat = 42
    /// 再點一次已選的
    var again: (() -> Void)?
    @Namespace private var space
    @State private var width: CGFloat = 1
    @GestureState private var held: Int?

    var body: some View {
        let now = held ?? pick
        HStack(spacing: 0) {
            ForEach(names.indices, id: \.self) { i in
                Text(names[i]).font(.system(size: 15, weight: i == now ? .bold : .medium)).lineLimit(1).minimumScaleFactor(0.7)
                    .foregroundStyle(i == now ? Hud.ink : Hud.sub).frame(maxWidth: .infinity).frame(height: height)
                    .background { if i == now { Capsule().fill(Hud.white).matchedGeometryEffect(id: "pick", in: space) } }
                    .contentShape(.rect)
                    .accessibilityAddTraits(i == now ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { pick = i }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = max($0, 1) }
        .gesture(DragGesture(minimumDistance: 0)
            .updating($held) { v, state, _ in if abs(v.translation.height) < 60 { state = index(v.location.x) } }
            .onEnded { v in
                guard abs(v.translation.height) < 60 else { return }
                let i = index(v.location.x)
                if i == pick { again?() } else { pick = i }
            })
        .animation(.spring(duration: 0.34, bounce: 0.18), value: now)
        .sensoryFeedback(.selection, trigger: now)
    }

    private func index(_ x: CGFloat) -> Int { min(max(Int(x / width * CGFloat(names.count)), 0), names.count - 1) }
}

/// 下一層的頁面：標題固定，內容捲動
struct Sheet<Content: View>: View {
    let title: String
    @ViewBuilder var content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) { content }.padding(.horizontal, 18).padding(.top, 8).padding(.bottom, 110)
        }
        .scrollEdgeEffectStyle(.soft, for: .top)
        .background { Night() }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
    }
}

/// 分組列表：一格一片，整組外側圓、內側方
struct Cells<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        Group(subviews: content) { items in
            VStack(spacing: 3) {
                ForEach(Array(items.enumerated()), id: \.element.id) { i, item in
                    let top: CGFloat = i == 0 ? 26 : 8, low: CGFloat = i == items.count - 1 ? 26 : 8
                    item.padding(.horizontal, 14).padding(.vertical, 13).frame(maxWidth: .infinity, minHeight: 62, alignment: .leading)
                        .tile(UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: low, bottomTrailingRadius: low, topTrailingRadius: top, style: .continuous))
                }
            }
        }
        .padding(.top, 8)
    }
}

struct Caption: View {
    let text: String

    var body: some View { Text(text).font(.system(size: 14, weight: .semibold)).foregroundStyle(Hud.sub).padding(.leading, 6).padding(.top, 20) }
}

/// 名稱與小字說明
struct Named: View {
    let name: String
    var note = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.system(size: 16)).foregroundStyle(Hud.text)
            if !note.isEmpty { Text(note).font(.system(size: 13)).foregroundStyle(Hud.sub) }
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
            Segments(names: options, pick: $pick).padding(3).background(.black.opacity(0.18), in: .capsule).overlay { Capsule().strokeBorder(.white.opacity(0.16), lineWidth: 0.8) }
        }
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
        .tint(Hud.accent)
    }
}

/// 帶底色的圖示方塊
struct SignTile: View {
    let sign: Sign

    var body: some View {
        let color = Color(argb: sign.color)
        Image(sign.icon).resizable().scaledToFit().foregroundStyle(color).padding(8).frame(width: 40, height: 40)
            .background(LinearGradient(colors: [color.opacity(0.08), color.opacity(0.24)], startPoint: .top, endPoint: .bottom), in: .rect(cornerRadius: 12))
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
        let at = values.firstIndex(of: value) ?? 0
        HStack(spacing: 4) {
            Named(name: name, note: note)
            Spacer(minLength: 8)
            key("minus", at > 0) { value = values[at - 1] }
            Text(format(value)).font(Hud.figure(19)).foregroundStyle(Hud.text).frame(minWidth: 50).contentTransition(.numericText())
            key("plus", at < values.count - 1) { value = values[at + 1] }
        }
        .animation(.snappy, value: value)
        .sensoryFeedback(.selection, trigger: value)
        .accessibilityElement(children: .combine)
        .accessibilityValue(format(value))
        .accessibilityAdjustableAction { way in
            if way == .increment, at < values.count - 1 { value = values[at + 1] }
            if way == .decrement, at > 0 { value = values[at - 1] }
        }
    }

    private func key(_ icon: String, _ on: Bool, _ act: @escaping () -> Void) -> some View {
        Button(action: act) { Image(systemName: icon).font(.system(size: 16, weight: .semibold)).foregroundStyle(on ? Hud.text : Hud.off).frame(width: 44, height: 44).background(.white.opacity(0.1), in: .circle) }
            .buttonStyle(Press()).disabled(!on)
    }
}

/// 選單列：名稱、目前的設定與箭頭，之間只有細線
struct Row: View {
    let name: String
    var now = ""
    let to: Layer
    var last = false

    var body: some View {
        NavigationLink(value: to) {
            HStack(spacing: 8) {
                Text(name).font(.system(size: 17)).foregroundStyle(Hud.text)
                Spacer(minLength: 12)
                Text(now).font(.system(size: 15)).foregroundStyle(Hud.sub).multilineTextAlignment(.trailing).lineLimit(2)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Hud.off)
            }
            .padding(.horizontal, 4).frame(minHeight: 60).contentShape(.rect)
        }
        .buttonStyle(Press())
        .overlay(alignment: .bottom) { if !last { Rectangle().fill(.white.opacity(0.1)).frame(height: 0.6) } }
    }
}

/// 白色的主要按鈕
struct Primary: View {
    let label: String
    let act: () -> Void

    var body: some View {
        Button(action: act) { Text(label).font(.system(size: 17, weight: .bold)).foregroundStyle(Hud.ink).frame(maxWidth: .infinity).frame(height: 52).background(Hud.white, in: .capsule) }.buttonStyle(Press())
    }
}

struct Chip: View {
    let label: String
    let act: () -> Void

    var body: some View {
        Button(action: act) { Text(label).font(.system(size: 15, weight: .semibold)).foregroundStyle(Hud.text).frame(maxWidth: .infinity).frame(height: 50).tile(.capsule).contentShape(.capsule) }
            .buttonStyle(Press()).padding(.top, 10)
    }
}

/// 進度條；沒有在更新時不佔位置
struct Progress: View {
    let part: Double
    var color = Hud.silver
    var height: CGFloat = 6

    var body: some View {
        Capsule().fill(.white.opacity(0.16)).frame(height: height).overlay(alignment: .leading) {
            GeometryReader { g in Capsule().fill(color).frame(width: max(height, g.size.width * min(max(part, 0), 1))) }
        }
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
