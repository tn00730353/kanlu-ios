#if targetEnvironment(simulator)
import Kanlu
import SwiftUI

/// 模擬器截圖用的固定畫面，不會編進手機版
@MainActor enum Demo {
    static var drive: Drive?
    static var info: CamInfo?

    static func setUp(_ model: Model) {
        let d = UserDefaults.standard
        if let page = d.string(forKey: "page") { model.page = ["voice": .voice, "settings": .settings][page] ?? .drive }
        if d.object(forKey: "ride") != nil { model.settings.moto = true }
        let layers: [String: Layer] = ["ahead": .ahead, "timing": .timing, "over": .over, "tones": .tones, "kinds": .kinds, "samples": .samples, "manner": .manner, "auto": .auto, "look": .look, "island": .island, "roads": .roads, "upcoming": .upcoming, "about": .about, "access": .access]
        if let l = d.string(forKey: "layer"), let to = layers[l] { model.path = [to] }
        guard let name = d.string(forKey: "demo") else { return }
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
        default:
            drive = Drive(running: true, speed: 0, limit: 0, moto: false, place: road("建國一路", "", [], RoadMatcher.companion.NO_LANES), placeAt: now)
        }
    }
}
#endif
