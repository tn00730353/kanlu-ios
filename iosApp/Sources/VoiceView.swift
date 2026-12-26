import Kanlu
import SwiftUI

private let passNames = ["關閉", "提示音", "說「通過」", "兩者"]
private let manners = ["語音", "提示音", "靜音"]

struct VoiceView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let o = model.settings
        Form {
            Group {
                Section("聲音") {
                    ForEach(Array(Sounds.shared.SPEAKERS.enumerated()), id: \.offset) { i, s in
                        Option(name: s.name, note: s.note, on: i == Int(o.speaker)) {
                            model.touch { o.speaker = Int32(i) }
                            model.listen(["dist_300", "fixed_40"])
                        }
                    }
                    Choice(name: "音量", options: ["小", "中", "大", "最大"], pick: Binding(get: { Int(o.volume) }, set: { v in
                        model.touch { o.volume = Int32(v) }
                        model.listen(["sfx_detect", "dist_300", "fixed"])
                    }))
                    Row(name: "試聽", to: .samples)
                }
                Section("提醒") {
                    Row(name: "提醒時機", now: o.stages.map { "\($0)" }.joined(separator: "、") + " 公尺", to: .timing)
                    Row(name: "超速", now: (o.tolerance == 0 ? "一超過就提醒" : "超過 \(o.tolerance)") + (o.overRepeat == 0 ? "，只說一次" : "，\(o.overRepeat) 秒重複"), to: .over)
                    Row(name: "通過時", now: passNames[min(max(Int(o.pass), 0), 3)], to: .pass)
                    Row(name: "提示音", now: tones, to: .tones)
                    Row(name: "提醒種類", now: kinds, to: .kinds)
                    Row(name: "播報方式", now: manners[min(max(Int(o.voice), 0), 2)], to: .manner)
                }
            }
            .listRowBackground(Hud.cell)
        }
        .night()
        .navigationTitle("播報")
        .toolbarTitleDisplayMode(.inlineLarge)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { ModePill() } }
    }

    private var tones: String {
        let all = Set(Tone.entries.map { model.settings.tone(t: $0) })
        return all.count == 1 ? Sounds.shared.STYLE_NAMES[Int(all.first!)] : "分開選"
    }
    private var kinds: String {
        let on = CamKind.entries.filter { model.settings.isOn(kind: $0) }.count
        return on == CamKind.entries.count ? "全部" : on == 0 ? "全部關閉" : "\(on) 種"
    }
}

/// 這一頁的設定機車與汽車各存一份
private struct ModeCaption: View {
    @EnvironmentObject private var model: Model
    var body: some View { Text(model.settings.moto ? "機車模式的設定" : "汽車模式的設定") }
}

struct TimingPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let o = model.settings
        Sheet(title: "提醒時機") {
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Named(name: "播報距離", note: "公尺；800 以上用於快速道路")
                    LazyVGrid(columns: Array(repeating: GridItem(spacing: 8), count: 3), spacing: 8) {
                        ForEach(AlertOptions.companion.STAGES.map { Int(truncating: $0) }, id: \.self) { m in
                            Toggle(isOn: model.flag({ o.stages.contains { Int(truncating: $0) == m } }, { _ in o.toggleStage(meters: Int32(m)) })) { Text("\(m)").frame(maxWidth: .infinity) }
                        }
                    }
                    .toggleStyle(.button).buttonStyle(.bordered).buttonBorderShape(.capsule)
                }
                .padding(.vertical, 4)
                Choice(name: "播報內容", options: ["完整", "標準", "精簡"], pick: model.number({ o.detail }, { o.detail = $0 }))
                Choice(name: "倒數提示音", note: "最後 150 公尺", options: ["關閉", "超速時", "一律"], pick: Binding(get: { Int(o.beep) }, set: { v in
                    model.touch { o.beep = Int32(v) }
                    if v > 0 { model.listen(Tone.beep.sample) }
                }))
                Switch(name: "區間均速", note: "每公里報一次", on: model.flag({ o.sectionReport }, { o.sectionReport = $0 }))
            } header: { ModeCaption() }
        }
    }
}

struct OverPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let o = model.settings
        let gaps = [0, 5, 8, 15, 30]
        Sheet(title: "超速") {
            Section {
                Steps(name: "寬容值", note: "km/h", values: Array(0...15), value: model.number({ o.tolerance }, { o.tolerance = $0 })) { $0 == 0 ? "0" : "+\($0)" }
                Choice(name: "重複提醒", options: ["一次", "5 秒", "8 秒", "15 秒", "30 秒"], pick: Binding(get: { gaps.firstIndex(of: Int(o.overRepeat)) ?? 2 }, set: { v in model.touch { o.overRepeat = Int32(gaps[v]) } }))
                Switch(name: "報車速", on: model.flag({ o.saySpeed }, { o.saySpeed = $0 }))
                Steps(name: "車速上限", note: "不分路段", values: [0] + Array(stride(from: 40, through: 130, by: 5)), value: model.number({ o.cap }, { o.cap = $0 })) { $0 == 0 ? "關閉" : "\($0)" }
            } header: { ModeCaption() }
        }
    }
}

private func passClips(_ pass: Int) -> [String] { (pass != 2 ? ["sfx_pass"] : []) + (pass != 1 ? ["passed"] : []) }

struct PassPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        Sheet(title: "通過時") {
            Section {
                Choice(name: "通過測速點後", options: passNames, pick: Binding(get: { Int(model.settings.pass) }, set: { v in
                    model.touch { model.settings.pass = Int32(v) }
                    if v > 0 { model.listen(passClips(v)) }
                }))
            } header: { ModeCaption() }
        }
    }
}

struct MannerPage: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let o = model.settings
        Sheet(title: "播報方式") {
            Section {
                Choice(name: "方式", options: manners, pick: model.number({ o.voice }, { o.voice = $0 }))
                Choice(name: "語速", options: ["慢", "標準", "快"], pick: Binding(get: { Int(o.rate) }, set: { v in
                    model.touch { o.rate = Int32(v) }
                    model.listen(["dist_300", "fixed_60"])
                }))
                Choice(name: "背景音樂", options: ["降低", "暫停", "不變"], pick: model.number({ o.music }, { o.music = $0 }))
                Switch(name: "藍牙延遲補償", note: "開頭被截斷時開啟", on: model.flag({ o.bluetoothLead == 1 }, { o.bluetoothLead = $0 ? 1 : 0 }))
            }
        }
    }
}

struct KindsPage: View {
    @EnvironmentObject private var model: Model
    private let list: [(CamKind, String)] = [(.fixed, "固定桿、隧道內"), (.redSpeed, "路口"), (.red, "路口"), (.section, "進出與均速"), (.mobile, "地點與常設路段"), (.tech, "違停、行人、平交道")]

    var body: some View {
        Sheet(title: "提醒種類") {
            Section {
                ForEach(list, id: \.0) { kind, note in
                    Switch(icon: Sign.companion.of(kind: kind), name: kind.label, note: note, on: model.flag({ model.settings.isOn(kind: kind) }, { model.settings.setOn(kind: kind, on: $0) }))
                }
            }
        }
    }
}

struct TonesPage: View {
    @EnvironmentObject private var model: Model
    @State private var picking: Pick?

    struct Pick: Identifiable {
        let id: String
        let tones: [Tone]
    }

    var body: some View {
        Sheet(title: "提示音") {
            Section {
                ForEach(Tone.entries, id: \.key) { t in
                    Button { picking = Pick(id: t.label, tones: [t]) } label: {
                        LabeledContent { Text(Sounds.shared.STYLE_NAMES[Int(model.settings.tone(t: t))]) } label: { Named(name: t.label, note: t.note) }.contentShape(.rect)
                    }
                }
            }
            Section { Button("全部套用同一款") { picking = Pick(id: "全部提示音", tones: Tone.entries) } }
        }
        .sheet(item: $picking) { ToneBox(title: $0.id, tones: $0.tones) }
    }
}

/// 分組列出所有款式，點選即套用並試聽
private struct ToneBox: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    let title: String
    let tones: [Tone]

    var body: some View {
        let now = Set(tones.map { Int(model.settings.tone(t: $0)) })
        let on = now.count == 1 ? now.first! : -1
        NavigationStack {
            Form {
                Section { cell("不發聲", Int(Sounds.shared.NONE), on) }
                ForEach(Sounds.shared.GROUPS, id: \.first) { group in
                    Section(String(group.first ?? "")) {
                        ForEach((group.second as? [KotlinInt] ?? []).map { Int(truncating: $0) }, id: \.self) { i in cell(Sounds.shared.STYLE_NAMES[i], i, on) }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成", systemImage: "checkmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }

    private func cell(_ name: String, _ i: Int, _ on: Int) -> some View {
        Option(name: name, on: i == on) {
            model.touch { tones.forEach { model.settings.setTone(t: $0, style: Int32(i)) } }
            model.listen(tones.count == 1 ? tones[0].sample : Tone.detect.sample + Tone.pass.sample)
        }
    }
}

/// 各種情況的範例聲音
struct SamplesPage: View {
    @EnvironmentObject private var model: Model

    private struct Item {
        let name: String
        let clips: [String]
        var sign: Sign?
    }

    private func near(_ clip: String) -> [String] { ["sfx_detect", "dist_300", clip] }

    var body: some View {
        Sheet(title: "試聽") {
            Group {
                group("測速照相", "", [
                    Item(name: "固定式", clips: near("fixed_50"), sign: .fixed), Item(name: "闖紅燈測速", clips: near("redspeed_60"), sign: .redSpeed),
                    Item(name: "闖紅燈", clips: near("red"), sign: .red), Item(name: "移動式", clips: near("mobile_70"), sign: .mobile),
                    Item(name: "隧道內", clips: near("fixed_80") + ["tunnel"], sign: .tunnel), Item(name: "學校附近", clips: near("fixed_30") + ["school"], sign: .fixed),
                    Item(name: "機車", clips: near("moto_40"), sign: .fixed), Item(name: "常設路段", clips: ["sfx_detect", "mobile_road_50"], sign: .road)])
                group("區間測速", "", [
                    Item(name: "接近", clips: near("section_90") + ["total_62"]), Item(name: "進入", clips: ["sfx_pass", "section_in", "total_62"]),
                    Item(name: "均速", clips: ["sfx_near", "left_3", "avg", "speed_58"]), Item(name: "均速過快", clips: ["sfx_over", "avg_over"]), Item(name: "結束", clips: ["sfx_pass", "section_out"])])
                group("科技執法", "", Sign.entries.filter { !$0.clip.isEmpty }.map { Item(name: $0.title, clips: ["sfx_detect", $0.clip], sign: $0) })
                group("距離", "公尺", AlertOptions.companion.STAGES.map { Item(name: "\($0)", clips: [$0 == 100 ? "sfx_near" : "sfx_detect", "dist_\($0)", "limit_50"]) })
                group("行車", "", [
                    Item(name: "超速", clips: ["sfx_over", "over_50", "cur", "speed_63"]), Item(name: "車速上限", clips: ["sfx_over", "cap", "cur", "speed_95"]),
                    Item(name: "通過", clips: passClips(Int(model.settings.pass))), Item(name: "倒數", clips: Tone.beep.sample),
                    Item(name: "定位完成", clips: ["gps_ok"]), Item(name: "定位中斷", clips: ["gps_lost"])])
            }
        }
    }

    private func group(_ name: String, _ note: String, _ items: [Item]) -> some View {
        Section(note.isEmpty ? name : "\(name)（\(note)）") {
            LazyVGrid(columns: Array(repeating: GridItem(spacing: 8), count: 3), spacing: 8) {
                ForEach(items.indices, id: \.self) { i in
                    Button { model.listen(items[i].clips) } label: {
                        VStack(spacing: 5) {
                            if let sign = items[i].sign { Image(sign.icon).resizable().scaledToFit().foregroundStyle(Color(argb: sign.color)).frame(width: 24, height: 24) }
                            Text(items[i].name).font(.subheadline).foregroundStyle(Hud.text).lineLimit(1).minimumScaleFactor(0.7)
                        }
                        .frame(maxWidth: .infinity, minHeight: items[i].sign == nil ? 28 : 54)
                    }
                }
            }
            .buttonStyle(.bordered).buttonBorderShape(.roundedRectangle(radius: 16))
            .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
        }
    }
}
