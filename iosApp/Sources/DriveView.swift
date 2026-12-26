import Kanlu
import SwiftUI

struct DriveView: View {
    static let tones: [UInt32] = Tint.entries.map { UInt32($0.tone) }
    @EnvironmentObject private var model: Model
    @Environment(\.scenePhase) private var phase
    @State private var stage = CGRect.zero

    var body: some View {
        let d = model.drive
        let asleep = phase == .background || model.page != .drive || !(model.paths[.drive] ?? []).isEmpty
        VStack(spacing: 0) {
            ZStack(alignment: .top) {
                Color.clear
                if d.running {
                    RoadCanvas(drive: d, paused: asleep)
                    Dial(drive: d)
                } else { idle.offset(y: RoadShape(size: stage.size).mid - 90) }
            }
            .frame(maxHeight: .infinity)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { stage = $0 }
            card(d).padding(.horizontal, 16).padding(.vertical, 8)
        }
        .background {
            Wind(speed: Double(d.running ? d.speed ?? 0 : 0), tone: tone(d), shape: RoadShape(size: stage.size), origin: stage.origin, lanes: d.hasLanes, paused: asleep).ignoresSafeArea()
        }
        .navigationTitle("看路")
        .toolbarTitleDisplayMode(.inlineLarge)
        .toolbar {
            if model.settings.voice == 2 {
                ToolbarItem(placement: .topBarTrailing) { Button("靜音中", systemImage: "speaker.slash.fill") { model.path = [.manner] } }
            }
            if d.running {
                ToolbarItem(placement: .topBarTrailing) { Button { model.app.stop() } label: { Label("停止", systemImage: "stop.fill").labelStyle(.titleAndIcon).fontWeight(.semibold) } }
            }
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
            ToolbarItem(placement: .topBarTrailing) { ModePill() }
        }
    }

    private func tone(_ d: Drive) -> UInt32 {
        if d.over { return 0xFF3D38 }
        if d.near { return 0xFFAD42 }
        return Self.tones[min(max(Int(model.settings.color), 0), Self.tones.count - 1)]
    }

    private var idle: some View {
        VStack(spacing: 0) {
            Button { model.app.start() } label: { Text("開始").font(.system(size: 32, weight: .bold)).foregroundStyle(Hud.text).frame(width: 180, height: 180).contentShape(.circle) }
                .buttonStyle(.plain).glassEffect(.regular.tint(Color(hex: tone(model.drive), 0.28)).interactive(), in: .circle)
            Text(model.app.problem.isEmpty ? "按下開始偵測測速點" : model.app.problem).font(.system(size: 16)).foregroundStyle(Color(hex: 0xDFE5E8)).padding(.top, 38)
            if !model.app.problem.isEmpty {
                Button("前往設定") { openSystem() }.buttonStyle(.glass).controlSize(.large).padding(.top, 20)
            }
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder private func card(_ d: Drive) -> some View {
        let shape = RoundedRectangle(cornerRadius: 30, style: .continuous)
        if d.running {
            Button { model.path = [.ahead] } label: { face { Next(drive: d) }.contentShape(shape) }
                .buttonStyle(.plain).glassEffect(.regular.interactive(), in: shape).accessibilityHint("看前方的測速點")
        } else { face { Summary() }.glassEffect(.regular, in: shape) }
    }

    private func face(@ViewBuilder _ content: () -> some View) -> some View {
        content().padding(.horizontal, 18).padding(.top, 15).padding(.bottom, 13).frame(maxWidth: .infinity, minHeight: 124, alignment: .leading)
    }
}

/// 開啟系統設定裡看路的那一頁
@MainActor func openSystem() {
    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
}

/// 沒在偵測時：上次行程或圖資筆數
private struct Summary: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let t = model.engine.trip, data = model.data
        VStack(alignment: .leading, spacing: 15) {
            if t.meters > 0 {
                Stats(items: [(t.kilometers, "上次公里"), (t.time, "時間"), (t.averageSpeed > 0 ? "\(t.averageSpeed)" : "--", "平均"), (t.maxSpeed > 0 ? "\(t.maxSpeed)" : "--", "最高")])
            } else { Stats(items: zip(data.counts, ["測速照相", "區間", "移動式", "科技執法"]).map { ("\($0)", $1) }) }
            Text(data.updating ? "測速圖資更新中 \(data.progress)%" : data.cameras.isEmpty ? "測速圖資載入中" : Say.join(["測速圖資 \(Say.day(data.camerasDate))", data.result]))
                .font(.system(size: 13)).foregroundStyle(Hud.sub).lineLimit(1)
        }
    }
}

/// 下一處測速點
private struct Next: View {
    @EnvironmentObject private var model: Model
    let drive: Drive

    var body: some View {
        let words = say
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                if let sign = words.sign { Image(sign.icon).resizable().scaledToFit().foregroundStyle(drive.tone).frame(width: 34, height: 34).padding(.trailing, 12) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(words.title).font(.system(size: 18, weight: .bold)).foregroundStyle(Hud.text)
                    if !words.detail.isEmpty { Text(words.detail).font(.system(size: 14)).foregroundStyle(Hud.sub).lineLimit(2) }
                }
                .minimumScaleFactor(0.8)
                Spacer(minLength: 8)
                if drive.meters > 0 {
                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text("\(drive.meters)").font(Hud.figure(42)).foregroundStyle(Hud.text).contentTransition(.numericText()).animation(.snappy, value: drive.meters)
                        Text("公尺").font(.system(size: 14)).foregroundStyle(Hud.sub)
                    }
                    .fixedSize()
                }
            }
            .frame(minHeight: 50)
            ProgressView(value: min(max(1 - Double(drive.meters) / 1000, 0), 1)).tint(drive.tone).opacity(drive.meters > 0 ? 1 : 0).padding(.top, 9)
            HStack {
                Text(foot.0)
                Spacer()
                Text(foot.1)
            }
            .font(.system(size: 13)).foregroundStyle(Hud.sub).lineLimit(1).padding(.top, 9)
        }
        .multilineTextAlignment(.leading)
        .accessibilityElement(children: .combine)
    }

    private var say: (sign: Sign?, title: String, detail: String) {
        if let i = model.info {
            // 距離已另外以大字顯示
            let main = drive.meters > 0 && i.distanceText.hasSuffix("公尺") ? (i.limitText.isEmpty ? "未標示速限" : i.limitText) : i.sign.clip.isEmpty ? i.distanceText : "科技執法・\(i.distanceText)"
            return (i.sign, i.title, [main, i.hint].filter { !$0.isEmpty }.joined(separator: "\n"))
        }
        if let r = model.engine.road { return (.road, AlertPlanner.companion.ROAD_TYPE, r.district + r.name) }
        if !model.app.problem.isEmpty { return (nil, model.app.problem, "到設定的定位權限裡開啟") }
        if !model.engine.hasFix && drive.speed == nil { return (nil, "GPS 定位中", "請稍候") }
        return (nil, "前方沒有測速點", "偵測中")
    }

    private var foot: (String, String) {
        if model.info != nil, let next = model.engine.following.first {
            let c = next.camera, limit = c.mainLimit > 0 ? c.mainLimit : c.slowLimit, far = Say.far(Int(next.meters))
            return ("接著 \(c.sign.title)" + (limit > 0 ? " \(limit)" : ""), "\(far.0) \(far.1)")
        }
        let t = model.engine.trip
        return ("\(t.kilometers) 公里・\(t.time)", t.averageSpeed > 0 ? "平均 \(t.averageSpeed)・最高 \(t.maxSpeed)" : "")
    }
}

/// 沿路會遇到的測速點，由近到遠；同一個路口的合成一列
struct AheadPage: View {
    @EnvironmentObject private var model: Model
    @State private var spots: [Spot] = []
    @State private var picked: Spot?
    @State private var marking = false

    struct Spot: Identifiable {
        let id: Int
        var points: [SpeedCameras.Match]
        var cameras: [SpeedCamera] { points.map(\.camera) }
        var meters: Int { Int(points[0].meters) }
        /// 有速限的先寫
        var main: SpeedCamera { cameras.first { $0.mainLimit > 0 } ?? cameras[0] }
        var titles: [String] { cameras.map(\.sign.title).reduce(into: []) { if !$0.contains($1) { $0.append($1) } } }
        var address: String { cameras.map(\.address).first { !$0.isEmpty && !$0.contains("違規") } ?? "" }
    }

    var body: some View {
        Sheet(title: "前方") {
            ForEach(spots) { spot in
                Button { picked = spot } label: { row(spot) }
            }
        }
        .overlay { if spots.isEmpty { ContentUnavailableView(model.engine.hasFix ? "這條路往前沒有測速點" : "等待定位", systemImage: model.engine.hasFix ? "checkmark.circle" : "location") } }
        .toolbar { ToolbarItem(placement: .topBarTrailing) { MarkButton(open: $marking) } }
        .task {
            while !Task.isCancelled {
                look()
                try? await Task.sleep(for: .seconds(2))
            }
        }
        .alert(picked?.titles.joined(separator: "、") ?? "", isPresented: Binding(get: { picked != nil }, set: { if !$0 { picked = nil } }), presenting: picked) { spot in
            Button("這裡不再提醒") {
                model.touch { model.engine.points.mute(cameras: spot.cameras) }
                look()
                model.say("已關閉，可在設定的「標記的測速點」恢復")
            }
            Button("取消", role: .cancel) {}
        } message: { Text($0.address) }
        .sheet(isPresented: $marking) { MarkBox() }
    }

    private func look() {
        spots = model.engine.ahead().reduce(into: [Spot]()) { out, point in
            if let last = out.last, Int(point.meters) - last.meters < 80 { out[out.count - 1].points.append(point) } else { out.append(Spot(id: out.count, points: [point])) }
        }.prefix(20).map { $0 }
    }

    private func row(_ spot: Spot) -> some View {
        let main = spot.main
        let others = spot.titles.filter { $0 != main.sign.title }
        let limit = CamInfo.companion.limitText(limit: main.mainLimit, slow: main.slowLimit, name: "速限")
        let far = Say.far(spot.meters)
        return HStack(alignment: .top, spacing: 12) {
            SignTile(sign: main.sign)
            VStack(alignment: .leading, spacing: 2) {
                Text(main.sign.title).font(.headline).foregroundStyle(Hud.text)
                if !others.isEmpty { Text(others.joined(separator: "、")).foregroundStyle(Hud.text) }
                if !spot.address.isEmpty { Text(spot.address).lineLimit(2) }
                let note = limit.isEmpty ? main.sign.note : limit
                if !note.isEmpty { Text(note) }
            }
            .font(.subheadline).foregroundStyle(Hud.sub)
            Spacer(minLength: 0)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(far.0).font(Hud.figure(28)).foregroundStyle(spot.id == 0 && spot.meters <= 300 ? Hud.amber : Hud.text)
                Text(far.1).font(.footnote).foregroundStyle(Hud.sub)
            }
            .fixedSize()
        }
        .multilineTextAlignment(.leading)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

struct MarkButton: View {
    @EnvironmentObject private var model: Model
    @Binding var open: Bool

    var body: some View { Button("標記目前位置", systemImage: "plus") { if model.engine.hasFix { open = true } else { model.say("尚未定位") } } }
}

/// 標記目前位置：選種類與速限
struct MarkBox: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var kind = 1
    @State private var limit = 50

    var body: some View {
        NavigationStack {
            Form {
                Choice(name: "種類", options: ["固定", "移動式", "闖紅燈", "科技"], pick: $kind)
                Steps(name: "速限", note: "", values: [0] + Array(stride(from: 20, through: 110, by: 10)), value: $limit) { $0 == 0 ? "不明" : "\($0)" }
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("標記測速點").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("標記", action: mark) }
            }
        }
        .presentationDetents([.height(300)])
    }

    private func mark() {
        let done = model.engine.mark(kind: [CamKind.fixed, .mobile, .redSpeed, .tech][kind], limit: Int32(limit))
        model.touch {}
        model.say(done ? "已標記" : "標記失敗，定位中斷")
        dismiss()
    }
}
