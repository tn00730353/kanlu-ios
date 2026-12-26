import AppIntents
import Kanlu
import SwiftUI

private let islands = ["關閉", "顯示", "接近時展開"]

struct SettingsView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let data = model.data, o = model.settings
        Form {
            Group {
                Section {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(data.updating ? "更新中 \(data.progress)%" : data.cameras.isEmpty ? "載入中" : "測速圖資 \(Say.day(data.camerasDate))").font(.headline).foregroundStyle(Hud.text)
                                Text(data.updating ? data.step : data.result.isEmpty ? "每日更新" : data.result).font(.subheadline).foregroundStyle(Hud.sub).lineLimit(1)
                            }
                            Spacer()
                            Button("更新") { model.data.refresh(force: true) }.buttonStyle(.glass).controlSize(.large).disabled(data.updating)
                        }
                        if data.updating { ProgressView(value: Double(min(max(data.progress, 0), 100)), total: 100) }
                        Stats(items: zip(data.counts, ["測速照相", "區間", "移動式", "科技執法"]).map { ("\($0)", $1) }, size: 25)
                    }
                    .padding(.vertical, 6)
                }
                Section("顏色") { Colors() }
                Section {
                    Row(name: "自動開始", now: "用「捷徑」", to: .auto)
                    Row(name: "動態島", now: islands[min(max(Int(o.island), 0), 2)], to: .island)
                    Row(name: "標記的測速點", now: model.engine.points.marked.isEmpty ? "無" : "\(model.engine.points.marked.count) 處", to: .marked)
                    Row(name: "道路圖資", now: Say.day(data.roadsDate), to: .roads)
                    Row(name: "定位權限", now: model.app.access, to: .access)
                    Row(name: "關於", now: "Dylan Liao 製作", to: .about)
                }
            }
            .listRowBackground(Hud.cell)
        }
        .night()
        .navigationTitle("設定")
        .toolbarTitleDisplayMode(.inlineLarge)
    }
}

struct AutoPage: View {
    @EnvironmentObject private var model: Model
    @Environment(\.openURL) private var openURL

    var body: some View {
        Sheet(title: "自動開始") {
            Section {
                Label("打開「捷徑」，到「自動化」按右上角的加號", systemImage: "1.circle.fill")
                Label("選「App」，挑 Google Maps，勾「已打開」與「立即執行」", systemImage: "2.circle.fill")
                Label("動作選看路的「開始偵測」", systemImage: "3.circle.fill")
                Button("打開捷徑") { if let url = URL(string: "shortcuts://") { openURL(url) } }
            } header: { Text("打開地圖時自動開始偵測") } footer: { Text("停止也一樣：觸發條件改成「已關閉」，動作選「停止偵測」。") }
            if !model.app.always {
                Section { Button("允許在背景開始") { model.app.denied ? openSystem() : model.app.askAlways() } } footer: { Text("定位設為「一律允許」後，才能在背景開始，不會切走地圖。") }
            }
        }
    }
}

/// 風的顏色
private struct Colors: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let now = Int(model.settings.color)
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 4), spacing: 8) {
            ForEach(Array(Tint.entries.enumerated()), id: \.offset) { i, tint in
                Swatch(color: Color(hex: UInt32(tint.tone)), name: tint.label, on: i == now) { model.touch { model.settings.color = Int32(i) } }
            }
        }
    }
}

/// 圓形色點與名稱
private struct Swatch: View {
    let color: Color
    let name: String
    let on: Bool
    let act: () -> Void

    var body: some View {
        Button(action: act) {
            VStack(spacing: 2) {
                Circle().fill(LinearGradient(colors: [color, color.mix(with: .black, by: 0.28)], startPoint: .topLeading, endPoint: .bottomTrailing)).frame(width: 26, height: 26)
                    .padding(4).overlay { Circle().strokeBorder(on ? Hud.white : .white.opacity(0.2), lineWidth: on ? 2 : 0.8) }
                    .frame(height: 42)
                Text(name).font(.system(size: 13)).foregroundStyle(on ? Hud.text : Hud.sub).lineLimit(1)
            }
            .frame(maxWidth: .infinity).contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityLabel(name).accessibilityAddTraits(on ? .isSelected : [])
    }
}

struct IslandPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        Sheet(title: "動態島") {
            Section {
                Choice(name: "偵測時顯示", note: "動態島與鎖定畫面", options: islands, pick: model.number({ model.settings.island }, { model.settings.island = $0 }))
            } footer: { Text("離測速點 300 公尺或超速時展開一次，不會發出提示音。") }
            if !Island.allowed { Section { Button("開啟「即時動態」權限") { openSystem() } } }
        }
    }
}

struct MarkedPage: View {
    @EnvironmentObject private var model: Model
    @State private var marking = false

    var body: some View {
        let points = model.engine.points
        Sheet(title: "標記的測速點") {
            ForEach(points.marked, id: \.self) { cam in
                HStack(spacing: 12) {
                    SignTile(sign: cam.sign)
                    Named(name: cam.kind.label, note: cam.limit > 0 ? "速限 \(cam.limit)" : "速限不明")
                    Spacer()
                    Button("刪除", role: .destructive) { model.touch { points.remove(camera: cam) } }.buttonStyle(.borderless).tint(.red)
                }
            }
            if points.mutedCount > 0 { Section { Button("恢復 \(points.mutedCount) 處的提醒") { model.touch { points.clearMuted() } } } }
        }
        .overlay { if points.marked.isEmpty && points.mutedCount == 0 { ContentUnavailableView("還沒有標記", systemImage: "mappin.slash", description: Text("偵測中按右上角的加號，標記目前位置")) } }
        .toolbar { ToolbarItem(placement: .topBarTrailing) { MarkButton(open: $marking) } }
        .sheet(isPresented: $marking) { MarkBox() }
    }
}

struct RoadsPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let data = model.data
        Sheet(title: "道路圖資") {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    Named(name: Say.join(["全台 \(Say.day(data.roadsDate))", data.roadsSize > 0 ? MapData.companion.sizeText(bytes: data.roadsSize) : ""]),
                          note: data.updating ? "更新中 \(data.progress)%・\(data.step)" : "路名、車道、機車規定・\(data.result.isEmpty ? "Wi-Fi 下自動更新" : data.result)")
                    if data.updating { ProgressView(value: Double(min(max(data.progress, 0), 100)), total: 100) }
                }
                Button("更新道路") { data.refresh(force: true) }.disabled(data.updating)
            }
            if !data.upcoming.isEmpty { Section { Row(name: "即將啟用的測速點", now: "\(data.upcoming.count) 處", to: .upcoming) } }
        }
    }
}

/// 已公布、還沒啟用的點
struct UpcomingPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let groups = Dictionary(grouping: model.data.upcoming, by: \.since).sorted { $0.key == "?" ? false : $1.key == "?" ? true : $0.key < $1.key }
        Sheet(title: "即將啟用") {
            ForEach(groups, id: \.key) { since, list in
                Section(title(since)) {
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
            Section {
                LabeledContent("定位", value: app.access)
                LabeledContent("精確位置", value: app.precise ? "已開啟" : "未開啟")
            } footer: { Text("「使用 App 期間」就能一直偵測到你按停止；要用「捷徑」在背景開始，才需要「一律允許」。") }
            Section {
                if !app.always && !app.denied { Button("改為一律允許") { app.askAlways() } }
                Button("開啟系統設定") { openSystem() }
            }
        }
    }
}

struct AboutPage: View {
    @EnvironmentObject private var model: Model
    @State private var license: License?
    @State private var asking = false

    struct License: Identifiable { let id, name: String }

    private var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "" }

    var body: some View {
        Sheet(title: "關於") {
            Section {
                LabeledContent("看路", value: version)
                LabeledContent("製作", value: "Dylan Liao")
            }
            Section {
                Button("複製診斷紀錄") {
                    UIPasteboard.general.string = report
                    model.say("已複製（含路名）")
                }
                Button("恢復預設值", role: .destructive) { asking = true }.tint(.red)
                    .confirmationDialog("恢復所有設定？標記的測速點會留著。", isPresented: $asking, titleVisibility: .visible) {
                        Button("恢復預設值", role: .destructive) { model.touch { model.settings.reset() } }
                    }
            }
            Section("資料來源") {
                Text("警政署、高公局、各縣市警察局與交通局，speedradar-data 彙整；部分地點參考「即時路況影像」網站；臺北市行穿線與禁停紅線（政府資料開放授權條款第 1 版）；「參考級別車道級」由內政部國土測繪中心航照判讀；© OpenStreetMap 貢獻者（ODbL）。定位不會上傳。以現場標誌為準。")
                    .font(.footnote).foregroundStyle(Hud.sub)
            }
            Section("授權") {
                ForEach([("圖示 Tabler Icons", "MIT", "tabler-icons"), ("數字字體 Saira", "OFL", "saira")], id: \.2) { name, kind, file in
                    Button { license = License(id: file, name: name) } label: { LabeledContent { Text(kind) } label: { Text(name).foregroundStyle(Hud.text) } }
                }
            }
        }
        .sheet(item: $license) { l in
            NavigationStack {
                ScrollView { Text((try? String(contentsOfFile: Bundle.main.path(forResource: "Assets/licenses/\(l.id)", ofType: "txt") ?? "", encoding: .utf8)) ?? "").font(.system(size: 12)).foregroundStyle(Hud.sub).padding(20) }
                    .navigationTitle(l.name).navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成", systemImage: "checkmark") { license = nil } } }
            }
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
