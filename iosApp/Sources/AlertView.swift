import Kanlu
import SwiftUI

/// 播報內容；汽車與機車各記一份
struct AlertView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let s = model.settings
        NavigationStack {
            Form {
                Section("聲音") {
                    Picker("播報", selection: model.number({ s.voice }, { s.voice = $0 })) {
                        Text("語音").tag(0)
                        Text("提示音").tag(1)
                        Text("關閉").tag(2)
                    }
                    .pickerStyle(.segmented)
                    Picker("人聲", selection: model.number({ s.speaker }, { s.speaker = $0 })) {
                        ForEach(Array(Sounds.shared.SPEAKERS.enumerated()), id: \.offset) { i, v in Text(v.name).tag(i) }
                    }
                    Picker("語速", selection: model.number({ s.rate }, { s.rate = $0 })) {
                        Text("慢").tag(0)
                        Text("標準").tag(1)
                        Text("快").tag(2)
                    }
                    Picker("音量", selection: model.number({ s.volume }, { s.volume = $0 })) {
                        Text("小").tag(0)
                        Text("中").tag(1)
                        Text("大").tag(2)
                        Text("最大").tag(3)
                    }
                    Picker("音樂", selection: model.number({ s.music }, { s.music = $0 })) {
                        Text("降低音量").tag(0)
                        Text("暫停").tag(1)
                        Text("不變").tag(2)
                    }
                    Button("試聽") { model.app.sampleVoice() }
                    NavigationLink("提示音") { ToneView() }
                }
                Section("提醒距離") {
                    ForEach(AlertOptions.companion.STAGES, id: \.self) { m in
                        Toggle("\(m) 公尺", isOn: Binding(get: { s.alerts.stages.contains(m) }, set: { _ in model.touch { s.toggleStage(meters: m.int32Value) } }))
                    }
                }
                Section("播報內容") {
                    Picker("內容", selection: model.alert({ $0.detail }, { $0.with(detail: $1) })) {
                        Text("完整").tag(Detail.full)
                        Text("標準").tag(Detail.normal)
                        Text("精簡").tag(Detail.brief)
                    }
                    .pickerStyle(.segmented)
                    Picker("倒數提示音", selection: model.alert({ Int($0.beep) }, { $0.with(beep: $1) })) {
                        Text("關閉").tag(0)
                        Text("超速時").tag(1)
                        Text("一律").tag(2)
                    }
                    Picker("通過時", selection: model.alert({ Int($0.pass) }, { $0.with(pass: $1) })) {
                        Text("關閉").tag(0)
                        Text("提示音").tag(1)
                        Text("說「通過」").tag(2)
                        Text("兩者").tag(3)
                    }
                    Toggle("區間每公里報均速", isOn: model.alert({ $0.sectionReport }, { $0.with(sectionReport: $1) }))
                }
                Section("超速") {
                    Stepper(value: model.alert({ Int($0.tolerance) }, { $0.with(tolerance: $1) }), in: 0...20) {
                        LabeledContent("寬容值", value: "\(s.alerts.tolerance) km/h")
                    }
                    Picker("重複提醒", selection: model.alert({ Int($0.overRepeat) }, { $0.with(overRepeat: $1) })) {
                        Text("一次").tag(0)
                        ForEach([5, 8, 15, 30], id: \.self) { Text("\($0) 秒").tag($0) }
                    }
                    Toggle("報車速", isOn: model.alert({ $0.saySpeed }, { $0.with(saySpeed: $1) }))
                    Picker("車速上限", selection: model.alert({ Int($0.cap) }, { $0.with(cap: $1) })) {
                        Text("不使用").tag(0)
                        ForEach(Array(stride(from: 40, through: 130, by: 10)), id: \.self) { Text("\($0) km/h").tag($0) }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Night())
            .navigationTitle("播報")
            .toolbar { ToolbarItem(placement: .topBarTrailing) { ModePicker() } }
        }
    }
}

/// 各用途的提示音款式，點一下就試聽
private struct ToneView: View {
    @EnvironmentObject private var model: Model

    var body: some View {
        let s = model.settings
        Form {
            ForEach(Tone.entries, id: \.key) { tone in
                Section(tone.note.isEmpty ? tone.label : "\(tone.label)・\(tone.note)") {
                    HStack {
                        Picker("款式", selection: Binding(get: { Int(s.tone(t: tone)) }, set: { v in
                            model.touch { s.setTone(t: tone, style: Int32(v)) }
                            model.app.sample(tone: tone)
                        })) {
                            ForEach(Array(Sounds.shared.STYLE_NAMES.enumerated()), id: \.offset) { i, name in Text(name).tag(i) }
                        }
                        Button { model.app.sample(tone: tone) } label: { Image(systemName: "play.fill") }.buttonStyle(.glass)
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Night())
        .navigationTitle("提示音")
    }
}

extension AlertOptions {
    /// 只改其中幾項
    func with(detail: Detail? = nil, tolerance: Int? = nil, overRepeat: Int? = nil, beep: Int? = nil, pass: Int? = nil, saySpeed: Bool? = nil, sectionReport: Bool? = nil, cap: Int? = nil) -> AlertOptions {
        doCopy(stages: stages, detail: detail ?? self.detail, tolerance: tolerance.map(Int32.init) ?? self.tolerance, overRepeat: overRepeat.map(Int32.init) ?? self.overRepeat,
               beep: beep.map(Int32.init) ?? self.beep, pass: pass.map(Int32.init) ?? self.pass, saySpeed: saySpeed ?? self.saySpeed, sectionReport: sectionReport ?? self.sectionReport,
               cap: cap.map(Int32.init) ?? self.cap)
    }
}
