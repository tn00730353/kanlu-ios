#if targetEnvironment(simulator) || DEMO
import Kanlu
import SwiftUI

/// 截圖與量流暢度用的固定畫面，不會編進正式版
@MainActor enum Demo {
    static var drive: Drive?
    static var info: CamInfo?

    static func setUp(_ model: Model) {
        let d = UserDefaults.standard
        if let page = d.string(forKey: "page") { model.page = ["voice": .voice, "settings": .settings][page] ?? .drive }
        #if targetEnvironment(simulator)
        if d.object(forKey: "color") != nil { model.settings.moto = true }
        #endif
        if d.bool(forKey: "bench") { Bench.run(model) }
        let layers: [String: Layer] = ["ahead": .ahead, "timing": .timing, "over": .over, "tones": .tones, "kinds": .kinds, "samples": .samples, "manner": .manner, "auto": .auto, "island": .island, "marked": .marked, "pass": .pass, "roads": .roads, "upcoming": .upcoming, "about": .about, "access": .access]
        if let l = d.string(forKey: "layer"), let to = layers[l] { model.path = [to] }
        if let name = d.string(forKey: "demo") { show(name) }
        if d.bool(forKey: "hush") { Task { await rehearse(model) } }
    }

    /// 不出聲，把語音與提示音交錯放一輪，看每一輪花多久、有沒有卡住
    private static func rehearse(_ model: Model) async {
        try? await Task.sleep(for: .seconds(1.5))
        let voice = model.app.voice
        voice.master = 0
        var times: [String] = []
        for clips in [["sfx_detect", "dist_300", "fixed_60"], ["sfx_beep", "sfx_beep", "sfx_beep2"], ["over", "sfx_pass"], ["moto_mode"]] {
            let from = Date.now
            model.app.listen(clips: clips)
            var began = false
            while -from.timeIntervalSinceNow < 12 {
                if voice.speaking { began = true } else if began { break }
                try? await Task.sleep(for: .milliseconds(20))
            }
            times.append(began ? String(format: "%.1f", -from.timeIntervalSinceNow) : "沒播")
        }
        // 一般播報在靜音時不該開口
        voice.sounding = false
        voice.play(cue: Cue(clips: ["over"], urgent: false, quiet: false), test: false)
        times.append(voice.speaking ? "靜音卻出聲" : "靜音正常")
        model.toast = times.joined(separator: "・") + (Diary.shared.text().contains("播放沒有結束") ? "・有卡住" : "")
    }

    static func show(_ name: String) {
        func lane(_ turn: String = "", ban: Bool = false, slow: Bool = false, moto: Bool = false) -> Lane { Lane(turn: turn, motoBanned: ban, motoOnly: moto, busOnly: false, slow: slow) }
        func road(_ title: String, _ ref: String, _ lanes: [Lane], _ note: String, two: Bool = false, marks: [LineMark] = [], curb: Curb = .unknown, end: Int32 = 600, zebra: Int32 = -1, viewed: Int32 = 0, walk: Bool = false, apron: Bool = false) -> RoadState {
            RoadState(name: title, ref: ref, level: "", lanes: lanes, twoWay: two, rule: .unknown, bikeBanned: false, toEnd: end, note: note, center: two ? .solid : .unknown, dividers: marks, curb: curb, zebra: zebra, unsure: false,
                      limit: 0, listed: 0, signs: RouteSign.companion.of(ref: ref, type: "P"), banHours: "", viewed: viewed, walk: walk, apron: apron)
        }
        let now = ProcessInfo.processInfo.systemUptime
        switch name {
        case "near":
            drive = Drive(running: true, speed: 52, limit: 60, slow: 50, meters: 260, moto: true, place: road("中山四路", "台1", [lane(ban: true), lane(), lane()], "3 車道", two: true, marks: [.solid, .dashed], curb: .red), placeAt: now)
            info = CamInfo(type: "固定式測速照相", limit: 60, distanceMeters: 260, distanceText: "260 公尺", avgSpeed: 0, currentSpeed: 52, id: "a", over: false, hint: "", sign: .fixed, slow: 50)
        case "over":
            drive = Drive(running: true, speed: 67, limit: 50, over: true, meters: 120, moto: true, place: road("博愛二路", "", [lane("left"), lane("through"), lane("through;right")], "3 車道", end: 40, viewed: 2024), placeAt: now)
            info = CamInfo(type: "闖紅燈及測速照相", limit: 50, distanceMeters: 120, distanceText: "120 公尺", avgSpeed: 0, currentSpeed: 67, id: "b", over: true, hint: "", sign: .redSpeed, slow: 0)
        case "walk":
            drive = Drive(running: true, speed: 38, limit: 50, moto: true, place: road("中正一路", "", [lane(ban: true), lane(), lane(slow: true)], "2 車道＋慢車道", marks: [.dashed, .line], viewed: 2024, walk: true), placeAt: now)
        case "":
            drive = nil
            info = nil
        default:
            drive = Drive(running: true, speed: 0, limit: 0, moto: false, place: road("建國一路", "", [], RoadMatcher.companion.NO_LANES), placeAt: now)
        }
    }
}

/// 逐頁量畫面更新：主執行緒的每秒格數、最久一次停頓、處理器用量、背景的風花多少時間
@MainActor final class Bench: NSObject {
    static var gpu = 0.0
    static var winds = 0
    private static let meter = Bench()
    private var last = 0.0
    private var frames = 0
    private var late = 0
    private var worst = 0.0
    private var gaps: [Int] = []

    @objc private func step(_ link: CADisplayLink) {
        let now = CACurrentMediaTime()
        if last > 0 {
            frames += 1
            worst = max(worst, now - last)
            if now - last > 0.025 { late += 1; gaps.append(Int((now - last) * 1000)) }
        }
        last = now
    }

    private func measure(_ name: String, _ act: () -> Void) async {
        act()
        try? await Task.sleep(for: .seconds(1.2))
        await watch(name) { try? await Task.sleep(for: .seconds(4)) }
    }

    private func watch(_ name: String, _ work: () async -> Void) async {
        (last, frames, late, worst, Bench.gpu, Bench.winds, gaps) = (0, 0, 0, 0, 0, 0, [])
        let cpu = clock(), from = CACurrentMediaTime()
        await work()
        let wall = CACurrentMediaTime() - from
        let used = Double(clock() - cpu) / Double(CLOCKS_PER_SEC) / wall * 100
        let line = String(format: "BENCH %@ 每秒 %.0f 格 停頓 %d 次 最久 %.0f ms 處理器 %.0f%% 風 %.0f 格 %.2f ms %@\n", name, Double(frames) / wall, late, worst * 1000, used, Double(Bench.winds) / wall, Bench.gpu / Double(max(Bench.winds, 1)) * 1000, "\(gaps)")
        FileHandle.standardError.write(Data(line.utf8))
    }

    private final class Quiet: Speech {
        func play(cue: Cue, test: Bool) {}
        func stop() {}
    }

    /// 沿博愛路往北走一段，量每次定位要算多久；用另一個引擎，不出聲也不影響行程
    private func fixes(_ model: Model) {
        let engine = Engine(data: model.data, speech: Quiet(), clock: { KotlinLong(value: Int64(ProcessInfo.processInfo.systemUptime * 1000)) })
        engine.start()
        var spent: [Double] = [], road = "無"
        for i in 0..<150 {
            let from = CACurrentMediaTime()
            engine.onFix(fix: Fix(lat: 22.6391 + Double(i) * 0.000126, lon: 120.3022 + Double(i) * 0.0000113, accuracy: 5, speed: KotlinDouble(value: 14), course: KotlinDouble(value: 0), age: 0))
            spent.append((CACurrentMediaTime() - from) * 1000)
            road = engine.place?.title ?? road
        }
        let line = String(format: "BENCH 定位 平均 %.1f ms 最久 %.1f ms 超過 8 ms 的 %d 次 路名 %@\n", spent.reduce(0, +) / Double(spent.count), spent.max() ?? 0, spent.filter { $0 > 8 }.count, road)
        FileHandle.standardError.write(Data(line.utf8))
        engine.stop()
    }

    static func run(_ model: Model) {
        let link = CADisplayLink(target: meter, selector: #selector(step))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 80, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        Task {
            try? await Task.sleep(for: .seconds(5))
            if UserDefaults.standard.integer(forKey: "bench") == 2 {
                await meter.watch("切頁") { for i in 1..<31 { withAnimation { model.page = [.drive, .voice, .settings][i % 3] }; try? await Task.sleep(for: .seconds(0.6)) } }
                exit(0)
            }
            await meter.measure("待命") {}
            for name in ["near", "walk", "wait"] { await meter.measure("行駛 \(name)") { Demo.show(name); model.touch {} } }
            await meter.watch("行駛 每秒更新") { for _ in 0..<4 { model.touch {}; try? await Task.sleep(for: .seconds(1)) } }
            Demo.show("")
            await meter.measure("播報") { model.page = .voice }
            await meter.measure("設定") { model.page = .settings }
            await meter.watch("切頁") { for i in 0..<9 { withAnimation { model.page = [.drive, .voice, .settings][i % 3] }; try? await Task.sleep(for: .seconds(0.6)) } }
            await meter.watch("進出下一層") { for to in [Layer.timing, .samples, .kinds, .about] { model.path = [to]; try? await Task.sleep(for: .seconds(0.7)); model.path = []; try? await Task.sleep(for: .seconds(0.7)) } }
            meter.fixes(model)
            exit(0)
        }
    }
}
#endif
