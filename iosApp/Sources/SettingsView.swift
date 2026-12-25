import Kanlu
import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var model: Model

    private func date(_ ms: Int64) -> String {
        ms == 0 ? "載入中" : Date(timeIntervalSince1970: Double(ms) / 1000).formatted(.dateTime.month(.defaultDigits).day())
    }

    var body: some View {
        let s = model.settings
        let data = model.data
        NavigationStack {
            Form {
                Section {
                    LabeledContent("測速點", value: "\(data.cameras.count) 處・\(date(data.camerasDate))")
                    LabeledContent("公告與速限", value: date(data.addonsDate))
                    LabeledContent("道路", value: "\(data.roadCount) 條・\(date(data.roadsDate))")
                    if data.updating {
                        ProgressView(value: Double(data.progress), total: 100) { Text(data.step).font(.subheadline) }
                    } else {
                        Button("更新圖資") { model.app.data.refresh(force: true) }
                        if !data.result.isEmpty { Text(data.result).font(.subheadline).foregroundStyle(.secondary) }
                    }
                } header: {
                    Text("圖資")
                } footer: {
                    Text("測速點每天檢查更新；道路圖資約 23 MB，只在 Wi-Fi 下自動更新。")
                }
                Section("提醒種類") {
                    ForEach(CamKind.entries, id: \.name) { kind in
                        Toggle(kind.label, isOn: Binding(get: { s.isOn(kind: kind) }, set: { v in model.touch { s.setOn(kind: kind, on: v) } }))
                    }
                }
                Section("畫面") {
                    Toggle("偵測時螢幕不關閉", isOn: Binding(get: { s.keepScreen == 1 }, set: { v in model.touch { s.keepScreen = v ? 1 : 0; model.app.awake() } }))
                    Picker("車速錶刻度", selection: model.number({ s.dialMax }, { s.dialMax = $0 })) {
                        ForEach([120, 160, 200, 240], id: \.self) { Text("\($0)").tag($0) }
                    }
                }
                Section {
                    LabeledContent("版本", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")
                    Text("Dylan Liao 製作")
                } footer: {
                    Text("測速點：政府資料開放平臺、各縣市警察局與交通局，由 speedradar-data 每日彙整。道路：© OpenStreetMap 貢獻者（ODbL）。速限與標線：交通部公路局、臺北市政府等公開資料。\n資料可能有遺漏或已變更，請以現場標誌為準。定位只在手機內比對，不會上傳。")
                }
            }
            .scrollContentBackground(.hidden)
            .background(Night())
            .navigationTitle("設定")
        }
    }
}
