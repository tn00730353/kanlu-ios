import AppIntents
import Kanlu
import SwiftUI

private let islands = ["關閉", "顯示", "接近時展開"]

struct SettingsView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let data = model.data, o = model.settings
        VStack(spacing: 0) {
            Header(title: "設定", pill: false) { EmptyView() }
            ScrollView {
                VStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 0) {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(data.updating ? "更新中 \(data.progress)%" : data.cameras.isEmpty ? "載入中" : "測速圖資 \(Say.day(data.camerasDate))").font(.system(size: 18, weight: .bold)).foregroundStyle(Hud.text)
                                Text(data.updating ? data.step : data.result.isEmpty ? "每日更新" : data.result).font(.system(size: 14)).foregroundStyle(Hud.sub).lineLimit(1)
                            }
                            Spacer()
                            Button { model.data.refresh(force: true) } label: { Text("更新").font(.system(size: 16, weight: .bold)).foregroundStyle(Hud.ink).frame(width: 76, height: 44).background(Hud.white, in: .capsule) }.buttonStyle(Press())
                        }
                        if data.updating { Progress(part: Double(data.progress) / 100).padding(.top, 12) }
                        Stats(items: zip(data.counts, ["測速照相", "區間", "移動式", "科技執法"]).map { ("\($0)", $1) }, size: 25).padding(.top, 18)
                    }
                    .padding(18).tile(RoundedRectangle(cornerRadius: 26, style: .continuous)).padding(.top, 6)
                    VStack(spacing: 0) {
                        Row(name: "自動開始", now: "用「捷徑」", to: .auto)
                        Row(name: "畫面與愛車", now: Ride.companion.at(i: o.ride).label, to: .look)
                        Row(name: "動態島", now: islands[min(max(Int(o.island), 0), 2)], to: .island)
                        Row(name: "標記的測速點", now: model.engine.points.marked.isEmpty ? "無" : "\(model.engine.points.marked.count) 處", to: .marked)
                        Row(name: "道路圖資", now: Say.day(data.roadsDate), to: .roads)
                        Row(name: "定位權限", now: model.app.access, to: .access)
                        Row(name: "關於", now: "Dylan Liao 製作", to: .about, last: true)
                    }
                    .padding(.top, 14)
                }
                .padding(.horizontal, 18).padding(.bottom, 110)
            }
        }
        .background { Night() }
    }
}

struct AutoPage: View {
    @EnvironmentObject private var model: Model
    @Environment(\.openURL) private var openURL

    var body: some View {
        Sheet(title: "自動開始") {
            Text("打開地圖時自動開始偵測").font(.system(size: 18, weight: .bold)).foregroundStyle(Hud.text).padding(.top, 10)
            Cells {
                step(1, "打開「捷徑」，到「自動化」按右上角的加號")
                step(2, "選「App」，挑 Google Maps，勾「已打開」與「立即執行」")
                step(3, "動作選看路的「開始偵測」")
            }
            Text("停止也一樣：觸發條件改成「已關閉」，動作選「停止偵測」。").font(.system(size: 14)).foregroundStyle(Hud.sub).padding(.horizontal, 6).padding(.top, 12)
            Primary(label: "打開捷徑") { if let url = URL(string: "shortcuts://") { openURL(url) } }.padding(.top, 18)
            if !model.app.always {
                Text("定位設為「一律允許」後，才能在背景開始，不會切走地圖。").font(.system(size: 14)).foregroundStyle(Hud.sub).padding(.horizontal, 6).padding(.top, 18)
                Chip(label: "允許在背景開始") { model.app.denied ? openSystem() : model.app.askAlways() }
            }
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        HStack(spacing: 14) {
            Text("\(n)").font(Hud.figure(20)).foregroundStyle(Hud.silver).frame(width: 18)
            Text(text).font(.system(size: 16)).foregroundStyle(Hud.text)
        }
    }
}

struct LookPage: View {
    @EnvironmentObject private var model: Model

    private var models: [String] { Ride.entries.map(\.label).reduce(into: []) { if !$0.contains($1) { $0.append($1) } } }
    /// 選了愛車才多一個車色
    private var tones: [UInt32] { DriveView.tones + (model.settings.ride > 0 ? [UInt32(Ride.companion.at(i: model.settings.ride).tone)] : []) }

    private func pick(_ i: Int) {
        model.touch {
            model.settings.ride = Int32(i)
            // 選了車，風也換成車色；不喜歡可以再改
            model.settings.windColor = i == 0 ? 0 : 4
        }
    }

    var body: some View {
        let o = model.settings
        Sheet(title: "畫面與愛車") {
            Caption(text: "愛車")
            VStack(spacing: 10) {
                ForEach(models, id: \.self) { name in RideCard(rides: Ride.entries.enumerated().filter { $1.label == name }.map { ($0, $1) }, now: Int(o.ride), pick: pick) }
            }
            .padding(.top, 8)
            Caption(text: "行駛畫面")
            Cells {
                Switch(name: "風隨車速流動", note: "關閉時只留靜止的霧", on: model.flag({ o.wind == 1 }, { o.wind = $0 ? 1 : 0 }))
                HStack(spacing: 4) {
                    Named(name: "風的顏色")
                    Spacer(minLength: 0)
                    ForEach(Array(tones.enumerated()), id: \.offset) { i, tone in
                        Dot(color: Color(hex: tone), on: i == Int(o.windColor), label: i == 4 ? "跟愛車一樣" : "顏色 \(i + 1)") { model.touch { o.windColor = Int32(i) } }
                    }
                }
                Choice(name: "玻璃", options: ["通透", "標準", "霧面"], pick: model.number({ o.glass }, { o.glass = $0 }))
                Switch(name: "螢幕恆亮", on: Binding(get: { o.keepScreen == 1 }, set: { v in
                    model.touch { o.keepScreen = v ? 1 : 0 }
                    model.app.awake()
                }))
            }
        }
    }
}

/// 圓形色點
private struct Dot: View {
    let color: Color
    let on: Bool
    let label: String
    let act: () -> Void

    var body: some View {
        Button(action: act) {
            Circle().fill(LinearGradient(colors: [color, color.mix(with: .black, by: 0.28)], startPoint: .topLeading, endPoint: .bottomTrailing)).frame(width: 24, height: 24)
                .padding(4).overlay { Circle().strokeBorder(on ? Hud.white : .white.opacity(0.2), lineWidth: on ? 2 : 0.8) }
                .frame(width: 40, height: 44).contentShape(.rect)
        }
        .buttonStyle(Press()).accessibilityLabel(label).accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// 一款車一張卡，車色用色點選；選到的那張有光掃過烤漆
private struct RideCard: View {
    let rides: [(Int, Ride)]
    let now: Int
    let pick: (Int) -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 24, style: .continuous)
        let on = rides.contains { $0.0 == now }
        let (index, ride) = rides.first { $0.0 == now } ?? rides[0]
        let paint = Color(hex: UInt32(ride.tone))
        HStack(spacing: 16) {
            Image(ride.icon).resizable().scaledToFit().frame(width: 108, height: 72)
                .overlay { if on { Shine().mask { Image(ride.icon).resizable().scaledToFit() } } }
            VStack(alignment: .leading, spacing: 2) {
                Text(ride.label).font(.system(size: 17, weight: .bold)).foregroundStyle(Hud.text)
                if rides.count > 1 {
                    HStack(spacing: 2) { ForEach(rides, id: \.0) { i, r in Dot(color: Color(hex: UInt32(r.tone)), on: i == now, label: "\(r.label) 車色 \(i)") { pick(i) } } }.padding(.leading, -4)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.system(size: 22)).foregroundStyle(on ? Hud.white : Hud.off)
        }
        .padding(.horizontal, 16).frame(height: 96)
        .background { LinearGradient(colors: [paint.opacity(on ? 0.34 : 0.1), paint.opacity(0.02)], startPoint: .leading, endPoint: .trailing).clipShape(shape) }
        .tile(shape)
        .overlay { if on { shape.strokeBorder(paint.opacity(0.9), lineWidth: 1.6) } }
        .contentShape(shape)
        .onTapGesture { pick(index) }
        .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
    }
}

private struct Shine: View {
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        TimelineView(.animation(paused: still)) { clock in
            let t = clock.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 3.2) / 1.1
            GeometryReader { g in
                LinearGradient(colors: [.clear, .white.opacity(0.75), .clear], startPoint: .leading, endPoint: .trailing)
                    .frame(width: g.size.width * 0.3).rotationEffect(.degrees(18)).scaleEffect(y: 1.6).offset(x: g.size.width * (-0.4 + 1.8 * min(t, 1)))
            }
        }
        .opacity(still ? 0 : 1).allowsHitTesting(false)
    }
}

struct IslandPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        Sheet(title: "動態島") {
            Cells {
                Choice(name: "偵測時顯示", note: "動態島與鎖定畫面", options: islands, pick: model.number({ model.settings.island }, { model.settings.island = $0 }))
            }
            Text("離測速點 300 公尺或超速時展開一次，不會發出提示音。").font(.system(size: 14)).foregroundStyle(Hud.sub).padding(.horizontal, 6).padding(.top, 12)
            if !Island.allowed { Chip(label: "開啟「即時動態」權限") { openSystem() } }
        }
    }
}

struct MarkedPage: View {
    @EnvironmentObject private var model: Model
    @State private var marking = false

    var body: some View {
        let points = model.engine.points
        Sheet(title: "標記的測速點") {
            if points.marked.isEmpty { Text("還沒有標記").font(.system(size: 16)).foregroundStyle(Hud.sub).padding(.top, 12) }
            Cells {
                ForEach(points.marked, id: \.self) { cam in
                    HStack(spacing: 12) {
                        SignTile(sign: cam.sign)
                        Named(name: cam.kind.label, note: cam.limit > 0 ? "速限 \(cam.limit)" : "速限不明")
                        Spacer()
                        Button("刪除") { model.touch { points.remove(camera: cam) } }.font(.system(size: 15, weight: .semibold)).foregroundStyle(Hud.red).frame(width: 60, height: 44)
                    }
                }
            }
            if points.mutedCount > 0 { Chip(label: "恢復 \(points.mutedCount) 處的提醒") { model.touch { points.clearMuted() } } }
        }
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("標記目前位置") { model.engine.hasFix ? marking = true : model.say("尚未定位") } } }
        .sheet(isPresented: $marking) { MarkBox() }
    }
}

struct RoadsPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let data = model.data
        Sheet(title: "道路圖資") {
            VStack(alignment: .leading, spacing: 3) {
                Text(Say.join(["全台 \(Say.day(data.roadsDate))", data.roadsSize > 0 ? MapData.companion.sizeText(bytes: data.roadsSize) : ""])).font(.system(size: 17, weight: .bold)).foregroundStyle(Hud.text)
                Text(data.updating ? "更新中 \(data.progress)%・\(data.step)" : "路名、車道、機車規定・\(data.result.isEmpty ? "Wi-Fi 下自動更新" : data.result)").font(.system(size: 13)).foregroundStyle(Hud.sub)
                if data.updating { Progress(part: Double(data.progress) / 100).padding(.top, 8) }
            }
            .padding(16).frame(maxWidth: .infinity, alignment: .leading).tile(RoundedRectangle(cornerRadius: 26, style: .continuous)).padding(.top, 8)
            Chip(label: "更新道路") { data.refresh(force: true) }
            if !data.upcoming.isEmpty { Row(name: "即將啟用的測速點", now: "\(data.upcoming.count) 處", to: .upcoming, last: true).padding(.top, 14) }
        }
    }
}

/// 已公布、還沒啟用的點
struct UpcomingPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let groups = Dictionary(grouping: model.data.upcoming, by: \.since).sorted { $0.key == "?" ? false : $1.key == "?" ? true : $0.key < $1.key }
        Sheet(title: "即將啟用") {
            Text("啟用日起播報").font(.system(size: 13)).foregroundStyle(Hud.sub).padding(.leading, 6)
            ForEach(groups, id: \.key) { since, list in
                Caption(text: title(since))
                Cells {
                    ForEach(list, id: \.self) { cam in
                        let parts = cam.address.split(separator: "（", maxSplits: 1).map(String.init)
                        HStack(spacing: 12) {
                            SignTile(sign: cam.sign)
                            Named(name: parts.first ?? cam.sign.title, note: parts.count > 1 ? parts[1].replacingOccurrences(of: "）", with: "") : cam.sign.title)
                        }
                    }
                }
            }
        }
    }

    private func title(_ since: String) -> String {
        let p = since.split(separator: "-").compactMap { Int($0) }
        return p.count == 3 ? "\(p[0]) 年 \(p[1]) 月 \(p[2]) 日" : "日期未定"
    }
}

struct AccessPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let app = model.app!
        Sheet(title: "定位權限") {
            Cells {
                line("定位", app.access)
                line("精確位置", app.precise ? "已開啟" : "未開啟")
            }
            Text("「使用 App 期間」就能一直偵測到你按停止；要用「捷徑」在背景開始，才需要「一律允許」。").font(.system(size: 14)).foregroundStyle(Hud.sub).padding(.horizontal, 6).padding(.top, 12)
            if !app.always && !app.denied { Chip(label: "改為一律允許") { app.askAlways() } }
            Chip(label: "開啟系統設定") { openSystem() }
        }
    }

    private func line(_ name: String, _ now: String) -> some View {
        HStack {
            Text(name).font(.system(size: 16)).foregroundStyle(Hud.text)
            Spacer()
            Text(now).font(.system(size: 15)).foregroundStyle(Hud.sub)
        }
    }
}

struct AboutPage: View {
    @EnvironmentObject private var model: Model
    @State private var license: License?
    @State private var asking = false

    struct License: Identifiable { let id: String }

    private var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "" }

    var body: some View {
        Sheet(title: "關於") {
            Text("看路 \(version)").font(.system(size: 20, weight: .bold)).foregroundStyle(Hud.text).padding(.top, 10)
            Text("Dylan Liao 製作").font(.system(size: 15)).foregroundStyle(Hud.sub).padding(.top, 2)
            Chip(label: "複製診斷紀錄") {
                UIPasteboard.general.string = report
                model.say("已複製（含路名）")
            }
            .padding(.top, 8)
            Chip(label: "恢復預設值") { asking = true }
                .confirmationDialog("恢復所有設定？標記的測速點會留著。", isPresented: $asking, titleVisibility: .visible) {
                    Button("恢復預設值", role: .destructive) { model.touch { model.settings.reset() } }
                }
            Caption(text: "資料來源")
            Text("警政署、高公局、各縣市警察局與交通局，speedradar-data 彙整；部分地點參考「即時路況影像」網站；臺北市行穿線與禁停紅線（政府資料開放授權條款第 1 版）；「參考級別車道級」由內政部國土測繪中心航照判讀；© OpenStreetMap 貢獻者（ODbL）。定位不會上傳。以現場標誌為準。")
                .font(.system(size: 13)).foregroundStyle(Hud.sub).padding(.horizontal, 6).padding(.top, 8)
            Caption(text: "授權")
            ForEach([("圖示 Tabler Icons", "MIT", "tabler-icons"), ("數字字體 Saira", "OFL", "saira")], id: \.2) { name, kind, file in
                Button { license = License(id: file) } label: {
                    HStack {
                        Text(name).font(.system(size: 17)).foregroundStyle(Hud.text)
                        Spacer()
                        Text(kind).font(.system(size: 15)).foregroundStyle(Hud.sub)
                    }
                    .padding(.horizontal, 4).frame(minHeight: 54).contentShape(.rect)
                }
                .buttonStyle(Press())
            }
        }
        .sheet(item: $license) { l in
            ScrollView { Text((try? String(contentsOfFile: Bundle.main.path(forResource: "Assets/licenses/\(l.id)", ofType: "txt") ?? "", encoding: .utf8)) ?? "").font(.system(size: 12)).foregroundStyle(Hud.sub).padding(20) }
        }
    }

    private var report: String {
        let d = model.data
        return """
        === 看路 iOS \(version)（\(UIDevice.current.systemVersion)）===
        狀態=\(model.engine.status) 定位=\(model.app.access) 精確=\(model.app.precise) 模式=\(model.settings.moto ? "機車" : "汽車") 播報=\(model.settings.voice) 動態島=\(model.settings.island)/\(Island.allowed)
        測速點=\(d.cameras.count) 道路=\(d.roadCount) \(d.result)
        \(Diary.shared.text())
        """
    }
}
