import SwiftUI

/// 顏色只表示狀態：銀白一般、琥珀接近測速點、紅色超速
enum Hud {
    static let base = Color(hex: 0x0D1114)
    static let silver = Color(hex: 0xE3EDF1)
    static let amber = Color(hex: 0xFFB648)
    static let red = Color(hex: 0xFF5A52)
    static let green = Color(hex: 0x62DFA3)
    static let text = Color(hex: 0xF3F6F7)
    static let sub = Color(hex: 0xBCC6CB)
    static let off = Color(hex: 0x7C878D)
    static let sign = Color(hex: 0xD8142A)
    static let ink = Color(hex: 0x0D1114)
    static let white = Color(hex: 0xF3F6F7)
    /// 表單每一列的底
    static let cell = Color.white.opacity(0.08)

    /// 大字用細的，牌子與距離用粗的
    static func light(_ size: CGFloat) -> Font { .custom("SairaThin-Light", fixedSize: size) }
    static func figure(_ size: CGFloat) -> Font { .custom("SairaThin-Medium", fixedSize: size) }
}

extension Color {
    init(hex: UInt32, _ opacity: Double = 1) {
        self.init(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255, opacity: opacity)
    }
}

/// 速限牌：白底紅圈
struct LimitSign: View {
    let value: Int
    let size: CGFloat

    var body: some View {
        ZStack {
            Circle().fill(.white)
            Circle().strokeBorder(Hud.sign, lineWidth: size * 0.115)
            Text("\(value)").font(Hud.figure(size * (value >= 100 ? 0.4 : 0.5))).foregroundStyle(Hud.ink).lineLimit(1)
        }
        .frame(width: size, height: size)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("速限 \(value)")
    }
}
