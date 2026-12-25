import CoreText
import Kanlu
import SwiftUI

/// 行駛頁中央的版面：上方車速數字，下方透視路面
struct RoadShape {
    var size = CGSize.zero

    /// 車速數字的字高與中心高度；背景的風以它為中心分開
    var digits: CGFloat { min(size.width * 0.45, size.height * 0.35) }
    var mid: CGFloat { digits * 0.9 }
    var top: CGFloat { mid + digits * 0.62 }
    var bottom: CGFloat { size.height - 30 }
    var half: CGFloat { size.width * 0.47 }
    var cx: CGFloat { size.width / 2 }
    var depth: CGFloat { bottom - top }

    /// t：0 在遠方，1 在車前
    func y(_ t: CGFloat) -> CGFloat { top + depth * pow(t, 1.9) }
    /// lane：-1 為路面左緣，1 為右緣
    func x(_ lane: CGFloat, _ t: CGFloat) -> CGFloat { cx + half * lane * (0.06 + 0.94 * pow(t, 1.9)) }

    func quad(_ left: CGFloat, _ right: CGFloat, _ far: CGFloat, _ near: CGFloat) -> Path {
        Path { p in
            p.addLines([CGPoint(x: x(left, far), y: y(far)), CGPoint(x: x(right, far), y: y(far)), CGPoint(x: x(right, near), y: y(near)), CGPoint(x: x(left, near), y: y(near))])
            p.closeSubpath()
        }
    }
}

/// 畫面上的即時狀態
struct Drive {
    var running = false
    var speed: Int?
    var limit = 0
    /// 慢車道另訂的速限
    var slow = 0
    var over = false
    /// 到前方測速點的公尺數，沒有時為 0
    var meters = 0
    var moto = false
    var place: RoadState?
    /// [place] 更新的時間（開機起的秒數）
    var placeAt = 0.0

    var near: Bool { (1...300).contains(meters) }
    var tone: Color { over ? Hud.red : near ? Hud.amber : Hud.silver }
    var hasLanes: Bool { running && !(place?.lanes.isEmpty ?? true) }
}

/// 路面流過的距離；定位一秒才更新一次，中間平滑過去
private final class Flow {
    private(set) var travel: CGFloat = 0
    private(set) var pace: CGFloat = 0
    private var last = 0.0

    func step(_ now: Double, speed: CGFloat, live: Bool) {
        let dt = last == 0 ? 0 : min(now - last, 0.1)
        last = now
        // 停著時也慢慢流動
        let want = max(speed, 9)
        pace += (want - pace) * min(dt * 2.5, 1)
        if abs(want - pace) < 0.5 { pace = want }
        // 車道線一段 4 公尺、間隔 6 公尺
        if live { travel = (travel + pace / 3.6 * dt / 10).truncatingRemainder(dividingBy: 1) }
    }
}

/// 透視路面。標線只照資料畫，沒有車道資料時不畫車道線
struct RoadCanvas: View {
    let drive: Drive
    let paused: Bool
    @State private var flow = Flow()
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 60, paused: paused)) { clock in
            Canvas { context, size in
                _ = clock.date
                let now = ProcessInfo.processInfo.systemUptime
                flow.step(now, speed: CGFloat(drive.speed ?? 0), live: !still)
                RoadPainter(drive: drive, shape: RoadShape(size: size), travel: flow.travel, pace: flow.pace, now: now).paint(context)
            }
        }
        .accessibilityHidden(true)
    }
}

private struct RoadPainter {
    /// 畫面上看得到幾段
    static let dashes = 5
    /// 有人行道時，路面右緣讓到這裡
    static let walkEdge: CGFloat = 0.74
    /// 白實線外的路面寬度
    static let apron: CGFloat = 0.2
    /// 離路口多近開始顯示指向線
    static let arrowMeters: CGFloat = 200
    static let yellow = Color(hex: 0xFFC91F)
    static let paving = Color(hex: 0xC9B7A2)

    let drive: Drive
    let shape: RoadShape
    let travel: CGFloat
    let pace: CGFloat
    let now: Double
    let rim: CGFloat
    let edge: CGFloat
    /// 各車道左緣的位置，慢車道與機車道比較窄
    let cut: [CGFloat]
    let lanes: [Lane]

    init(drive: Drive, shape: RoadShape, travel: CGFloat, pace: CGFloat, now: Double) {
        self.drive = drive
        self.shape = shape
        self.travel = travel
        self.pace = pace
        self.now = now
        lanes = drive.place?.lanes ?? []
        rim = drive.place?.walk == true ? Self.walkEdge : 1
        edge = drive.place?.apron == true ? rim - Self.apron : rim
        let wide = lanes.map { $0.narrow ? CGFloat(0.64) : 1 }
        let unit = (edge + 1) / max(wide.reduce(0, +), 0.001)
        cut = wide.reduce(into: [-1]) { $0.append($0.last! + $1 * unit) }
    }

    private func fade(_ colors: [Color], _ at: [CGFloat]) -> GraphicsContext.Shading {
        .linearGradient(Gradient(stops: zip(colors, at).map { .init(color: $0, location: $1) }), startPoint: CGPoint(x: 0, y: shape.top), endPoint: CGPoint(x: 0, y: shape.bottom))
    }

    /// 由細到粗的一段線
    private func bar(_ lane: CGFloat, _ a: CGFloat, _ b: CGFloat, _ width: (CGFloat) -> CGFloat) -> Path {
        Path { p in
            let wa = width(a) / 2, wb = width(b) / 2
            p.addLines([CGPoint(x: shape.x(lane, a) - wa, y: shape.y(a)), CGPoint(x: shape.x(lane, a) + wa, y: shape.y(a)),
                        CGPoint(x: shape.x(lane, b) + wb, y: shape.y(b)), CGPoint(x: shape.x(lane, b) - wb, y: shape.y(b))])
            p.closeSubpath()
        }
    }

    func paint(_ context: GraphicsContext) {
        guard shape.depth > 0 else { return }
        var c = context
        let w = shape.size.width
        c.fill(shape.quad(-1, rim, 0, 1), with: fade([.white.opacity(0), .white.opacity(0.11), .white.opacity(0)], [0, 0.55, 1]))
        sides(&c, w)
        crossing(&c, w)
        // 機車模式：不能騎的車道、橋或整條路變淡
        let banned = drive.moto && (drive.place?.rule == .banned || drive.place?.rule == .smallBanned)
        let closed = drive.moto && !banned ? lanes.indices.filter { lanes[$0].motoBanned || lanes[$0].busOnly } : []
        let dim = banned || !closed.isEmpty
        let whole: (CGFloat, CGFloat) = (-1.1, rim + (rim < 1 ? 0.03 : 0.1))
        let shut: [(CGFloat, CGFloat)] = banned ? [whole] : closed.map { (cut[$0], cut[$0 + 1]) }
        if dim {
            c.drawLayer { layer in
                marks(&layer, w)
                layer.blendMode = .destinationOut
                for (left, right) in shut {
                    layer.fill(strip(left, right, from: 0), with: .color(.black.opacity(0.72)))
                }
            }
        } else { marks(&c, w) }
        pavement(&c, w)
        words(&c, dim)
    }

    /// 第 i 段虛線在路面上的位置
    private func part(_ i: Int, _ more: CGFloat) -> CGFloat {
        let at: CGFloat = (CGFloat(i) + travel + more) / CGFloat(Self.dashes)
        return min(max(at, 0), 1)
    }

    /// 行進時兩側的光一段段往車子流過來；沒有車道資料的路也看得出在動
    private func sides(_ c: inout GraphicsContext, _ w: CGFloat) {
        let moving = min(pace / 20, 1)
        func light(_ k: Double) -> GraphicsContext.Shading { fade([drive.tone.opacity(0), drive.tone.opacity(k), drive.tone.opacity(0)], [0, 0.6, 1]) }
        for side in [-1, rim] {
            c.fill(bar(side, 0, 1) { _ in w * 0.006 }, with: light(1 - 0.65 * moving))
            for i in -1..<Self.dashes {
                let a = part(i, 0), b = part(i, 0.5)
                if b > a { c.fill(bar(side, a, b) { w * (0.004 + 0.006 * $0) }, with: light(moving)) }
            }
        }
    }

    /// 測速點的位置畫在標線底下；有車道時中間放淡，兩端留亮
    private func crossing(_ c: inout GraphicsContext, _ w: CGFloat) {
        guard drive.meters > 0 else { return }
        let t = min(max(1 - CGFloat(drive.meters) / 1000, 0.3), 0.93)
        let from = CGPoint(x: shape.x(-0.96, t), y: shape.y(t)), to = CGPoint(x: shape.x(rim - 0.04, t), y: shape.y(t))
        for (wide, k) in [(0.03, 0.19), (0.016, 0.38), (0.006, 1.0)] as [(CGFloat, Double)] {
            let full = drive.tone.opacity(k), soft = drive.tone.opacity(lanes.isEmpty ? k : k / 3)
            let shade = GraphicsContext.Shading.linearGradient(Gradient(stops: [.init(color: full, location: 0), .init(color: soft, location: 0.16), .init(color: soft, location: 0.84), .init(color: full, location: 1)]), startPoint: from, endPoint: to)
            c.stroke(Path { $0.move(to: from); $0.addLine(to: to) }, with: shade, style: StrokeStyle(lineWidth: w * wide * (0.4 + 0.6 * t), lineCap: .round))
        }
    }

    /// 實線不能斷，用明暗起伏表現前進
    private func solid(_ c: inout GraphicsContext, _ lane: CGFloat, _ color: Color, _ w: CGFloat) {
        let moving = min(pace / 20, 1)
        var stops: [Gradient.Stop] = []
        for i in 0...24 {
            let t: CGFloat = 0.15 + 0.85 * CGFloat(i) / 24
            let turn: CGFloat = t * CGFloat(Self.dashes) - travel
            let wave: CGFloat = 0.5 + 0.5 * CoreGraphics.cos(turn * 2 * CGFloat.pi)
            let k = Double(1 - 0.25 * moving * wave)
            stops.append(Gradient.Stop(color: color.opacity(k), location: CoreGraphics.pow(t, 1.9)))
        }
        c.fill(bar(lane, 0.15, 1) { w * (0.001 + 0.006 * $0) }, with: .linearGradient(Gradient(stops: stops), startPoint: CGPoint(x: 0, y: shape.top), endPoint: CGPoint(x: 0, y: shape.bottom)))
    }

    private func strip(_ left: CGFloat, _ right: CGFloat, from: CGFloat = 0.1) -> Path { shape.quad(left, right, from, 1) }

    private func tint(_ c: inout GraphicsContext, _ left: CGFloat, _ right: CGFloat, _ color: Color, _ k: Double) {
        c.fill(strip(left, right), with: fade([color.opacity(0), color.opacity(k), color.opacity(k / 2)], [0, 0.5, 1]))
    }

    private func marks(_ c: inout GraphicsContext, _ w: CGFloat) {
        guard let place = drive.place else { return }
        for (i, lane) in lanes.enumerated() {
            if lane.motoOnly { tint(&c, cut[i], cut[i + 1], Color(hex: 0x1E88E5), 0.55) } else if lane.slow { tint(&c, cut[i], cut[i + 1], .white, 0.14) }
        }
        // 雙向之間為黃線，車道之間為白線，路邊為紅線或黃線
        let seam: CGFloat? = !lanes.isEmpty && place.twoWay ? -0.975 : nil
        if let seam, place.center == .solid {
            solid(&c, seam - 0.014, Self.yellow, w)
            solid(&c, seam + 0.014, Self.yellow, w)
        }
        if edge < rim { solid(&c, edge, .white, w) }
        let edges = lanes.count > 1 ? Array(cut[1..<lanes.count]) : []
        let kinds = edges.indices.map { $0 < place.dividers.count ? place.dividers[$0] : LineMark.unknown }
        for (at, kind) in zip(edges, kinds) {
            switch kind {
            case .solid:
                solid(&c, at - 0.014, .white, w)
                solid(&c, at + 0.014, .white, w)
            case .line: solid(&c, at, .white, w)
            case .solidLeft: solid(&c, at - 0.025, .white, w)
            case .solidRight: solid(&c, at + 0.025, .white, w)
            default: break
            }
        }
        if place.curb == .red { solid(&c, rim - 0.04, Hud.sign, w) } else if place.curb == .yellow { solid(&c, rim - 0.04, Self.yellow, w) }
        for i in -1..<Self.dashes {
            let a = part(i, 0), b = part(i, 0.4)
            guard b > a else { continue }
            let shade = Double(CoreGraphics.sin(CGFloat.pi * (a + b) / 2))
            let wide = { (_: CGFloat) in w * (0.002 + 0.007 * b) }
            if let seam, place.center == .dashed { c.fill(bar(seam, a, b, wide), with: .color(Self.yellow.opacity(0.88 * shade))) }
            for (at, kind) in zip(edges, kinds) where kind != .solid && kind != .line { c.fill(bar(at, a, b, wide), with: .color(.white.opacity(0.69 * shade))) }
        }
        signs(&c, place)
    }

    /// 兩次定位之間依實測車速推移，不會一格一格跳
    private var since: CGFloat { CGFloat(drive.speed ?? 0) / 3.6 * CGFloat(min(max(now - drive.placeAt, 0), 1.2)) }
    private var arrows: Bool { (drive.place.map { CGFloat($0.toEnd) } ?? .infinity) <= Self.arrowMeters && lanes.contains { !$0.turn.isEmpty } }
    private var zebraAt: CGFloat { drive.place.map { $0.zebra < 0 ? -1 : CGFloat($0.zebra) - since } ?? -1 }
    /// 路面上的字和箭頭停在路名牌上緣，不被蓋住
    private var reach: CGFloat {
        guard let place = drive.place, !place.title.isEmpty else { return 0.97 }
        let board = shape.size.height - (Plate.tags(place).isEmpty ? 43 : 59)
        return min(pow(min(max((board - shape.top) / shape.depth, 0.3), 1), 1 / 1.9), 0.97)
    }
    private var arrowAt: CGFloat { reach - 0.4 * max(CGFloat(drive.place?.toEnd ?? 0) - since, 0) / Self.arrowMeters }

    /// 行人穿越道與指向線
    private func signs(_ c: inout GraphicsContext, _ place: RoadState) {
        if zebraAt > 0 {
            // 有指向線時，穿越道在箭頭前方
            let near = arrows ? arrowAt - 0.33 : 0.93 - 0.5 * zebraAt / 60
            let far = near - 0.13
            if far > 0 {
                for i in 0..<11 {
                    let step: CGFloat = (rim + 0.94) / 11
                    let a: CGFloat = -0.97 + step * (CGFloat(i) + 0.22), b: CGFloat = -0.97 + step * (CGFloat(i) + 0.78)
                    c.fill(shape.quad(a, b, far, near), with: .color(.white.opacity(0.9)))
                }
            }
        }
        guard arrows else { return }
        for (i, lane) in lanes.enumerated() where !lane.turn.isEmpty {
            // 指向線隨距離由遠而近，停在車前
            guard let ground = Ground(shape, cut[i], cut[i + 1], near: arrowAt, length: 0.3) else { continue }
            for part in LaneMarks.arrow(lane.turn, 2 / (cut[i + 1] - cut[i])) { c.fill(ground.lay(part), with: .color(.white.opacity(0.95))) }
        }
    }

    /// 人行道：路緣外側一塊塊的鋪面，行進時跟著往後退
    private func pavement(_ c: inout GraphicsContext, _ w: CGFloat) {
        guard rim < 1 else { return }
        tint(&c, rim + 0.035, 1, Self.paving, 0.44)
        let slabs = Self.dashes * 3
        let drift = (travel * 3).truncatingRemainder(dividingBy: 1)
        for i in 0..<slabs {
            let t = (CGFloat(i) + drift) / CGFloat(slabs)
            guard t >= 0.12 else { continue }
            let line = Path { $0.move(to: CGPoint(x: shape.x(rim + 0.035, t), y: shape.y(t))); $0.addLine(to: CGPoint(x: shape.x(1, t), y: shape.y(t))) }
            c.stroke(line, with: .color(Color.black.opacity(Double(0.56 * t))), lineWidth: w * (0.001 + 0.003 * t))
        }
    }

    private func words(_ c: inout GraphicsContext, _ dim: Bool) {
        guard zebraAt <= 0 else { return }
        for (i, lane) in lanes.enumerated() {
            let text = lane.motoBanned ? "禁行機車" : lane.motoOnly ? "機車道" : lane.slow ? "慢車道" : lane.busOnly ? "公車專用" : ""
            let near = arrows && !lane.turn.isEmpty ? arrowAt - 0.32 : min(reach, 0.95)
            guard !text.isEmpty, let ground = Ground(shape, cut[i], cut[i + 1], near: near, length: text.count > 3 ? 0.42 : 0.34) else { continue }
            let color = lane.motoBanned ? Self.yellow.opacity(dim ? 0.65 : 1) : .white
            c.fill(ground.lay(LaneMarks.text(text, 2 / (cut[i + 1] - cut[i]))), with: .color(color))
        }
    }
}

/// 把單位方格貼到路面上的一塊
private struct Ground {
    let l0, l1, w0, w1, y0, y1: CGFloat

    init?(_ s: RoadShape, _ left: CGFloat, _ right: CGFloat, near: CGFloat, length: CGFloat) {
        let far = near - length
        guard far > 0.01 else { return nil }
        l0 = s.x(left, far)
        l1 = s.x(left, near)
        w0 = s.x(right, far) - l0
        w1 = s.x(right, near) - l1
        y0 = s.y(far)
        y1 = s.y(near)
    }

    /// 遠處的字跟著路面一起縮短
    private func at(_ p: CGPoint) -> CGPoint {
        let w = 1 / ((1 - p.y) / w0 + p.y / w1)
        let k = abs(w1 - w0) < 0.01 ? p.y : (w - w0) / (w1 - w0)
        return CGPoint(x: l0 + (l1 - l0) * k + p.x * w, y: y0 + (y1 - y0) * k)
    }

    func lay(_ path: Path) -> Path {
        Path { out in
            path.forEach { e in
                switch e {
                case .move(let p): out.move(to: at(p))
                case .line(let p): out.addLine(to: at(p))
                case .quadCurve(let p, let a): out.addQuadCurve(to: at(p), control: at(a))
                case .curve(let p, let a, let b): out.addCurve(to: at(p), control1: at(a), control2: at(b))
                case .closeSubpath: out.closeSubpath()
                }
            }
        }
    }
}

/// 畫在路面上的標線，座標為單位方格
private enum LaneMarks {
    private static let known: Set = ["through", "left", "right", "sharp_left", "sharp_right", "slight_left", "slight_right", "merge_to_left", "merge_to_right", "reverse"]

    /// 一個車道可同時有多個方向，例如直行加右轉
    static func arrow(_ turn: String, _ lanes: CGFloat) -> [Path] {
        let ways = turn.split(separator: ";").map(String.init).filter(known.contains)
        guard !ways.isEmpty else { return [] }
        // 車道越寬，箭頭相對越窄，維持形狀
        let k = min(max(lanes / 2.6, 0.45), 1.05)
        var out: [Path] = []
        func line(_ s: CGFloat, _ p: [CGFloat]) {
            out.append(Path { path in
                path.addLines(stride(from: 0, to: p.count, by: 2).map { CGPoint(x: 0.5 + p[$0] * s * k, y: p[$0 + 1]) })
                path.closeSubpath()
            })
        }
        line(1, [-0.045, 1, 0.045, 1, 0.045, 0.5, -0.045, 0.5])
        for way in ways {
            let s: CGFloat = way.contains("left") ? -1 : 1
            switch way {
            case "through":
                line(1, [-0.045, 0.55, 0.045, 0.55, 0.045, 0.3, -0.045, 0.3])
                line(1, [0, 0, 0.13, 0.32, -0.13, 0.32])
            case "left", "right", "sharp_left", "sharp_right":
                line(s, [-0.045, 0.56, -0.045, 0.4, 0.06, 0.3, 0.2, 0.28, 0.2, 0.35, 0.1, 0.37, 0.045, 0.44, 0.045, 0.56])
                line(s, [0.46, 0.315, 0.17, 0.17, 0.17, 0.46])
            case "reverse":
                line(1, [-0.045, 0.55, 0.045, 0.55, 0.045, 0.2, -0.045, 0.2])
                line(1, [0.045, 0.3, 0.045, 0.18, -0.27, 0.18, -0.27, 0.3])
                line(1, [-0.27, 0.28, -0.18, 0.28, -0.18, 0.5, -0.27, 0.5])
                line(1, [-0.225, 0.78, -0.1, 0.48, -0.35, 0.48])
            default:
                line(1, [-0.045, 0.52, -0.045, 0.5, 0.23 * s - 0.04, 0.24, 0.23 * s + 0.04, 0.24, 0.045, 0.5, 0.045, 0.52])
                line(s, [0.34, 0.02, 0.38, 0.32, 0.1, 0.22])
            }
        }
        return out
    }

    private static var glyphs: [Character: Path] = [:]

    /// 一個字的外框，寬高約為 1，基線在 0、水平置中
    private static func glyph(_ c: Character) -> Path {
        if let done = glyphs[c] { return done }
        let text = String(c), units = Array(text.utf16)
        let base = UIFont.systemFont(ofSize: 100, weight: .bold) as CTFont
        let font = CTFontCreateForString(base, text as CFString, CFRange(location: 0, length: units.count))
        var ids = [CGGlyph](repeating: 0, count: units.count)
        guard CTFontGetGlyphsForCharacters(font, units, &ids, units.count), let shape = CTFontCreatePathForGlyph(font, ids[0], nil) else { return Path() }
        let wide = CTFontGetAdvancesForGlyphs(font, .horizontal, ids, nil, 1)
        let path = Path(shape).applying(CGAffineTransform(translationX: -wide / 2, y: 0)).applying(CGAffineTransform(scaleX: 0.01, y: 0.01))
        glyphs[c] = path
        return path
    }

    static func text(_ text: String, _ lanes: CGFloat) -> Path {
        let k = min(max(lanes / 3, 0.4), 1.1) * 0.46
        let step = 1 / CGFloat(text.count)
        return Path { out in
            for (i, c) in text.enumerated() {
                let middle = step * (CGFloat(i) + 0.5)
                out.addPath(glyph(c), transform: CGAffineTransform(a: k, b: 0, c: 0, d: -step * 0.86, tx: 0.5, ty: middle + 0.36 * step * 0.86))
            }
        }
    }
}

// MARK: - 不會動的部分

/// 車速、速限牌與路名牌
struct Dial: View {
    let drive: Drive

    var body: some View {
        GeometryReader { g in
            let shape = RoadShape(size: g.size)
            let w = g.size.width
            ZStack(alignment: .topLeading) {
                Color.clear
                Canvas { c, _ in digits(c, shape) }
                signs(w).padding(.trailing, w * 0.036).frame(maxWidth: .infinity, alignment: .trailing).offset(y: shape.top)
                if let place = drive.place { Plate(place: place).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom) }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("車速 \(drive.speed.map { "\($0)" } ?? "無")，\(drive.limit > 0 ? "速限 \(drive.limit)" : "無速限")\(drive.slow > 0 ? "，慢車道 \(drive.slow)" : "")\(drive.place.map { "，\($0.title)" } ?? "")")
    }

    private func digits(_ c: GraphicsContext, _ s: RoadShape) {
        func put(_ text: Text, _ x: CGFloat, base: CGFloat) {
            let t = c.resolve(text)
            let room = CGSize(width: s.size.width * 2, height: s.size.height)
            c.draw(t, at: CGPoint(x: x, y: base - t.firstBaseline(in: room)), anchor: .top)
        }
        let size = s.digits, kern = -0.035 * size
        let color = drive.speed == nil ? Hud.off : drive.over ? Color(hex: 0xFF8D86) : .white
        // 字距會加在最後一個字後面，往回一半才置中
        put(Text(drive.speed.map { "\($0)" } ?? "--").font(Hud.light(size)).kerning(kern).foregroundStyle(color), s.cx - kern / 2, base: s.mid + size * 0.35)
        if drive.over { put(Text("超速").font(.system(size: size * 0.115, weight: .bold)).foregroundStyle(Hud.red), s.cx, base: s.mid + size * 0.52) } else {
            put(Text("km/h").font(Hud.figure(size * 0.1)).foregroundStyle(Hud.sub), s.cx, base: s.mid + size * 0.52)
        }
    }

    /// 快慢車道速限不同時兩面牌並列，慢車道在外側
    private func signs(_ w: CGFloat) -> some View {
        let both = drive.limit > 0 && drive.slow > 0
        let d = w * (both ? 0.14 : 0.17)
        return HStack(alignment: .top, spacing: d * 0.14) {
            if drive.limit > 0 { sign(drive.limit, drive.slow > 0 ? "快車道" : "", d) }
            if drive.slow > 0 { sign(drive.slow, "慢車道", d) }
        }
    }

    private func sign(_ value: Int, _ name: String, _ d: CGFloat) -> some View {
        VStack(spacing: d * 0.07) {
            LimitSign(value: value, size: d)
            if !name.isEmpty { Text(name).font(.system(size: d * 0.25, weight: .bold)).foregroundStyle(.white) }
        }
    }
}

/// 道路盡頭下方：路線標誌、路名牌、車道說明與機車規定
struct Plate: View {
    let place: RoadState

    struct Tag: Hashable {
        let text: String
        let color: Color
        var filled = false
    }

    static func tags(_ r: RoadState) -> [Tag] {
        var out: [Tag] = []
        if !r.level.isEmpty { out.append(Tag(text: r.level, color: Hud.silver)) }
        if !r.note.isEmpty && r.note != RoadMatcher.companion.NO_LANES { out.append(Tag(text: r.note, color: Hud.sub)) }
        if r.viewed > 0 { out.append(Tag(text: RoadMatcher.companion.VIEWED, color: Hud.amber)) }
        if !r.ruleText.isEmpty {
            let bad = r.rule == .banned || r.rule == .smallBanned
            out.append(Tag(text: r.ruleText, color: bad ? Hud.red : r.rule == .allowed ? Hud.green : Hud.sub, filled: bad))
        }
        return out
    }

    var body: some View {
        let tags = Self.tags(place)
        VStack(spacing: 5) {
            if place.note == RoadMatcher.companion.NO_LANES && place.zebra < 0 {
                Text(place.note).font(.system(size: 14, weight: .semibold)).foregroundStyle(Hud.sub).padding(.bottom, 6)
            }
            if !place.title.isEmpty {
                HStack(spacing: 6) {
                    ForEach(Array(place.signs.enumerated()), id: \.offset) { RoadBadge(sign: $1, height: 30) }
                    Text(place.label).font(.system(size: 16, weight: .bold)).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.6)
                        .padding(.horizontal, 14).frame(height: 27)
                        .background { RoundedRectangle(cornerRadius: 7).fill(Color(hex: 0x17624A)).overlay { RoundedRectangle(cornerRadius: 5).strokeBorder(.white.opacity(0.8), lineWidth: 1.2).padding(1.6) } }
                }
                .frame(height: 30)
            }
            if !tags.isEmpty {
                HStack(spacing: 6) {
                    ForEach(tags, id: \.self) { tag in
                        Text(tag.text).font(.system(size: 13, weight: .bold)).foregroundStyle(tag.filled ? .white : tag.color).lineLimit(1)
                            .padding(.horizontal, 8).frame(height: 21).background(tag.filled ? tag.color : Color(hex: 0x1B222B), in: .capsule)
                    }
                }
                .minimumScaleFactor(0.8)
            }
        }
        .padding(.horizontal, 12)
        .offset(y: tags.isEmpty ? -8 : -2)
    }
}

/// 路線編號標誌：國道綠邊梅花、省道藍盾、快速公路紅盾、縣道與鄉道白底方框
struct RoadBadge: View {
    let sign: RouteSign
    let height: CGFloat

    var body: some View {
        Canvas { c, size in
            let box = CGRect(origin: .zero, size: size)
            switch sign.kind {
            case .national:
                c.fill(plum(box, 1), with: .color(Color(hex: 0x007A4D)))
                c.fill(plum(box, 0.84), with: .color(.white))
                text(c, box, .black, 0.58, 0.54, 0)
            case .provincial, .expressway:
                c.fill(shield(box), with: .color(.white))
                c.fill(shield(box.insetBy(dx: height * 0.055, dy: height * 0.055)), with: .color(Color(hex: sign.kind == .expressway ? 0xC8202F : 0x1450A0)))
                text(c, box, .white, 0.62, 0.5, -0.07)
            default:
                c.fill(Path(roundedRect: box, cornerRadius: height * 0.1), with: .color(.white))
                c.stroke(Path(roundedRect: box.insetBy(dx: height * 0.075, dy: height * 0.075), cornerRadius: height * 0.07), with: .color(.black), lineWidth: height * 0.055)
                text(c, box, .black, sign.kind == .county ? 0.72 : 0.84, 0.56, 0)
            }
        }
        .frame(width: height * CGFloat(sign.aspect), height: height)
        .accessibilityLabel(sign.area + sign.number)
    }

    private func text(_ c: GraphicsContext, _ box: CGRect, _ color: Color, _ width: CGFloat, _ high: CGFloat, _ shift: CGFloat) {
        func make(_ size: CGFloat) -> GraphicsContext.ResolvedText { c.resolve(Text(sign.area + sign.number).font(.system(size: size, weight: .bold)).foregroundStyle(color)) }
        let size = box.height * high
        let wide = make(size).measure(in: CGSize(width: 1000, height: 1000)).width
        c.draw(make(size * min(1, box.width * width / max(wide, 1))), at: CGPoint(x: box.midX, y: box.midY + box.height * shift))
    }

    private func plum(_ box: CGRect, _ scale: CGFloat) -> Path {
        let r = box.height / 2, cy = box.midY + r * 0.04, petal = r * (0.42 - (1 - scale))
        return Path { p in
            for i in 0..<5 {
                let a = -CGFloat.pi / 2 + CGFloat(i) * 2 * .pi / 5
                p.addEllipse(in: CGRect(x: box.midX + cos(a) * r * 0.57 - petal, y: cy + sin(a) * r * 0.57 - petal, width: petal * 2, height: petal * 2))
            }
            p.addEllipse(in: CGRect(x: box.midX - r * 0.57, y: cy - r * 0.57, width: r * 1.14, height: r * 1.14))
        }
    }

    /// 上寬下尖的盾形
    private func shield(_ b: CGRect) -> Path {
        let w = b.width, h = b.height
        func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: b.minX + w * x, y: b.minY + h * y) }
        return Path { p in
            p.move(to: at(0.1, 0.04))
            p.addQuadCurve(to: at(0.9, 0.04), control: at(0.5, 0.1))
            p.addQuadCurve(to: at(0.9, 0.64), control: at(1.04, 0.36))
            p.addQuadCurve(to: at(0.5, 1), control: at(0.76, 0.87))
            p.addQuadCurve(to: at(0.1, 0.64), control: at(0.24, 0.87))
            p.addQuadCurve(to: at(0.1, 0.04), control: at(-0.04, 0.36))
            p.closeSubpath()
        }
    }
}
