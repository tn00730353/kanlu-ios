import Kanlu
import SwiftUI

struct DriveView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let engine = model.engine
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    Dial(speed: engine.speed?.intValue, limit: Int(engine.shownLimit), slow: Int(engine.shownSlow), over: engine.over, top: Int(model.settings.dialMax))
                    if !model.app.problem.isEmpty { Problem(text: model.app.problem) }
                    if let info = engine.info { CameraCard(info: info, next: engine.following) }
                    if engine.running { RoadCard(place: engine.place, moto: model.settings.moto) }
                    Button { model.app.toggle() } label: {
                        Text(engine.running ? "停止偵測" : "開始偵測").font(.title3.bold()).frame(maxWidth: .infinity).padding(.vertical, 8)
                    }
                    .buttonStyle(.glassProminent)
                    .tint(engine.running ? Color.gray.opacity(0.5) : Color(red: 0.16, green: 0.5, blue: 0.85))
                    HStack {
                        Stat(value: engine.trip.kilometers, name: "公里")
                        Stat(value: engine.trip.time, name: "時間")
                        Stat(value: engine.trip.averageSpeed > 0 ? "\(engine.trip.averageSpeed)" : "--", name: "平均")
                        Stat(value: engine.trip.maxSpeed > 0 ? "\(engine.trip.maxSpeed)" : "--", name: "最高")
                    }
                    .padding(.vertical, 14)
                    .glassEffect(.regular, in: .rect(cornerRadius: 26))
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
            .background(Night(alarm: engine.over))
            .navigationTitle("看路")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Text(engine.status).font(.subheadline).foregroundStyle(.secondary).fixedSize() }
                ToolbarItem(placement: .topBarTrailing) { ModePicker() }
            }
        }
    }
}

/// 汽車／機車
struct ModePicker: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        Picker("模式", selection: Binding(get: { model.settings.moto }, set: { v in model.touch { model.settings.moto = v } })) {
            Image(systemName: "car.fill").accessibilityLabel("汽車").tag(false)
            Image(systemName: "motorcycle.fill").accessibilityLabel("機車").tag(true)
        }
        .pickerStyle(.segmented)
        .frame(width: 130)
    }
}

private struct Stat: View {
    let value: String
    let name: String

    var body: some View {
        VStack(spacing: 2) {
            Text(value).font(.title3.bold().monospacedDigit())
            Text(name).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
    }
}

private struct Problem: View {
    let text: String

    var body: some View {
        Button { if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) } } label: {
            Label(text, systemImage: "location.slash").frame(maxWidth: .infinity, alignment: .leading).padding(16)
        }
        .buttonStyle(.plain)
        .glassEffect(.regular.tint(.orange.opacity(0.3)).interactive(), in: .rect(cornerRadius: 26))
    }
}

/// 白底紅圈的速限牌
struct LimitSign: View {
    let limit: Int
    let size: CGFloat

    var body: some View {
        Circle().fill(.white)
            .overlay(Circle().strokeBorder(Color(red: 0.86, green: 0.08, blue: 0.16), lineWidth: size * 0.115).padding(size * 0.012))
            .overlay(Text("\(limit)").font(.system(size: size * (limit > 99 ? 0.36 : 0.46), weight: .heavy)).foregroundStyle(.black))
            .frame(width: size, height: size)
            .accessibilityElement()
            .accessibilityLabel("速限 \(limit)")
    }
}

/// 車速錶。速限以上的刻度為紅色；不知道速限時不畫紅色
private struct Dial: View {
    let speed: Int?
    let limit: Int
    let slow: Int
    let over: Bool
    let top: Int

    private func angle(_ v: Double) -> Double { 150 + min(max(v / Double(top), 0), 1) * 240 }

    var body: some View {
        ZStack {
            Canvas { g, size in
                let c = CGPoint(x: size.width / 2, y: size.height / 2)
                let r = min(size.width, size.height) / 2 - 8
                func point(_ v: Double, _ radius: CGFloat) -> CGPoint {
                    let a = angle(v) * .pi / 180
                    return CGPoint(x: c.x + cos(a) * radius, y: c.y + sin(a) * radius)
                }
                func arc(_ a: Double, _ b: Double, _ color: Color, _ width: CGFloat) {
                    var p = Path()
                    p.addArc(center: c, radius: r, startAngle: .degrees(angle(a)), endAngle: .degrees(angle(b)), clockwise: false)
                    g.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: width, lineCap: .round))
                }
                let end = Double(top)
                arc(0, end, .white.opacity(0.2), 6)
                if limit > 0 { arc(Double(limit), end, .red.opacity(0.75), 6) }
                if let speed { arc(0, Double(speed), over ? .red : Color(argb: Sign.fixed.color), 10) }
                for v in stride(from: 0, through: top, by: 10) {
                    let big = v % 20 == 0
                    var p = Path()
                    p.move(to: point(Double(v), r - 14))
                    p.addLine(to: point(Double(v), r - (big ? 28 : 21)))
                    let red = limit > 0 && v >= limit
                    g.stroke(p, with: .color(red ? .red : .white.opacity(big ? 0.9 : 0.4)), lineWidth: big ? 3 : 1.5)
                    if big { g.draw(Text("\(v)").font(.caption.bold()).foregroundStyle(.secondary), at: point(Double(v), r - 44)) }
                }
            }
            VStack(spacing: 0) {
                Text(speed.map(String.init) ?? "--").font(.system(size: 92, weight: .heavy).monospacedDigit()).foregroundStyle(over ? .red : .white).contentTransition(.numericText())
                Text("km/h").font(.headline).foregroundStyle(.secondary)
            }
        }
        .frame(height: 300)
        .overlay(alignment: .bottomTrailing) {
            HStack(alignment: .bottom, spacing: 6) {
                if slow > 0 {
                    VStack(spacing: 3) {
                        LimitSign(limit: slow, size: 58)
                        Text("慢車道").font(.caption2.bold())
                    }
                }
                if limit > 0 { LimitSign(limit: limit, size: 78) }
            }
        }
    }
}

private struct CameraCard: View {
    let info: CamInfo
    let next: [SpeedCameras.Match]

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 14) {
                Image(systemName: symbol(info.sign)).font(.title2).foregroundStyle(Color(argb: info.sign.color)).frame(width: 46, height: 46)
                    .background(Color(argb: info.sign.color).opacity(0.16), in: .rect(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 2) {
                    Text(info.title).font(.headline)
                    if !info.limitText.isEmpty { Text(info.limitText).font(.subheadline).foregroundStyle(.secondary) }
                }
                Spacer(minLength: 4)
                Text(info.distanceText).font(info.distanceMeters > 0 && info.sign.note.isEmpty ? .title.bold().monospacedDigit() : .subheadline.bold()).multilineTextAlignment(.trailing)
            }
            if info.distanceMeters > 0 { ProgressView(value: Double(max(0, 1000 - Int(info.distanceMeters))), total: 1000).tint(info.over ? .red : Color(argb: info.sign.color)) }
            if !info.hint.isEmpty { Text(info.hint).font(.footnote).foregroundStyle(.secondary) }
            ForEach(Array(next.enumerated()), id: \.offset) { _, m in
                HStack {
                    Image(systemName: symbol(m.camera.sign)).foregroundStyle(Color(argb: m.camera.sign.color)).frame(width: 24)
                    Text(m.camera.sign.title)
                    Spacer()
                    Text("\(m.meters / 10 * 10) 公尺").monospacedDigit().foregroundStyle(.secondary)
                }
                .font(.subheadline)
            }
        }
        .padding(18)
        .glassEffect(info.over ? .regular.tint(.red.opacity(0.45)) : .regular, in: .rect(cornerRadius: 28))
    }

    private func symbol(_ s: Sign) -> String {
        switch s.icon {
        case "fixed": "camera.fill"
        case "tunnel": "road.lanes.curved.right"
        case "redspeed", "light", "tech_red": "light.beacon.max.fill"
        case "section": "point.topleft.down.to.point.bottomright.curvepath"
        case "van": "truck.box.fill"
        case "road": "road.lanes"
        case "tech_rail": "train.side.front.car"
        case "tech_lrt": "tram.fill"
        case "tech_sidewalk", "tech_ped": "figure.walk"
        case "tech_park": "parkingsign"
        case "tech_truck": "truck.box.badge.clock"
        case "tech_turn": "arrow.turn.up.left"
        default: "video.fill"
        }
    }
}

/// 路名、編號標誌與本向車道。資料不足時直接說沒有，不畫
private struct RoadCard: View {
    let place: RoadState?
    let moto: Bool

    var body: some View {
        VStack(spacing: 10) {
            if let place, !place.unsure {
                HStack(spacing: 8) {
                    ForEach(Array(place.signs.enumerated()), id: \.offset) { _, s in RouteBadge(sign: s) }
                    Text(place.label).font(.headline)
                    if !place.level.isEmpty { Text(place.level).font(.caption.bold()).padding(.horizontal, 8).padding(.vertical, 3).background(.white.opacity(0.14), in: .capsule) }
                    Spacer(minLength: 0)
                }
                if !place.ruleText.isEmpty {
                    Text(place.ruleText).font(.subheadline.bold()).foregroundStyle(place.rule == .allowed ? .green : .yellow).frame(maxWidth: .infinity, alignment: .leading)
                }
                if place.lanes.isEmpty {
                    Text(place.note).font(.subheadline).foregroundStyle(.secondary)
                } else {
                    HStack(spacing: 0) {
                        ForEach(Array(place.lanes.enumerated()), id: \.offset) { i, lane in
                            LaneView(lane: lane, dim: moto && lane.motoBanned).frame(maxWidth: .infinity)
                            if i < place.dividers.count { Divider2(mark: place.dividers[i]) }
                        }
                    }
                    .frame(height: 84)
                }
            } else {
                Text(place?.note ?? "無車道級資訊").font(.subheadline).foregroundStyle(.secondary).frame(maxWidth: .infinity)
            }
        }
        .padding(18)
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
    }
}

/// 車道之間的線；圖資沒寫是虛線還是實線時畫淡一點
private struct Divider2: View {
    let mark: LineMark

    var body: some View {
        GeometryReader { g in
            Path { p in
                p.move(to: CGPoint(x: g.size.width / 2, y: 0))
                p.addLine(to: CGPoint(x: g.size.width / 2, y: g.size.height))
            }
            .stroke(.white.opacity(mark == .unknown ? 0.25 : 0.85), style: StrokeStyle(lineWidth: 3, dash: mark == .dashed || mark == .unknown ? [14, 12] : []))
        }
        .frame(width: 6)
    }
}

private struct LaneView: View {
    let lane: Lane
    let dim: Bool

    var body: some View {
        VStack(spacing: 6) {
            HStack(spacing: 2) {
                ForEach(Array(lane.turn.split(separator: ";").enumerated()), id: \.offset) { _, t in Image(systemName: arrow(String(t))) }
            }
            .font(.title2.bold())
            if lane.motoBanned { Text("禁行機車").foregroundStyle(.yellow) }
            if lane.motoOnly { Text("機車道").foregroundStyle(.cyan) }
            if lane.busOnly { Text("公車") }
        }
        .font(.caption2.bold())
        .opacity(dim ? 0.35 : 1)
    }

    private func arrow(_ turn: String) -> String {
        switch turn {
        case "left", "sharp_left": "arrow.turn.up.left"
        case "right", "sharp_right": "arrow.turn.up.right"
        case "slight_left", "merge_to_left": "arrow.up.left"
        case "slight_right", "merge_to_right": "arrow.up.right"
        case "reverse": "arrow.uturn.down"
        default: "arrow.up"
        }
    }
}

/// 國道、省道等編號
private struct RouteBadge: View {
    let sign: RouteSign

    var body: some View {
        let color: Color = switch sign.kind {
        case .national: Color(red: 0, green: 0.48, blue: 0.3)
        case .provincial: Color(red: 0.08, green: 0.31, blue: 0.63)
        case .expressway: Color(red: 0.78, green: 0.13, blue: 0.18)
        default: .white
        }
        let plain = sign.kind == .county || sign.kind == .township
        Text(sign.area + sign.number).font(.subheadline.bold()).foregroundStyle(plain ? .black : .white)
            .padding(.horizontal, 8).padding(.vertical, 3)
            .background(color, in: .rect(cornerRadius: 7))
            .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(plain ? .black : .white, lineWidth: 1.5))
    }
}
