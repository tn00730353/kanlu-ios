import ActivityKit
import SwiftUI
import WidgetKit

@main struct KualoWidgets: WidgetBundle {
    var body: some Widget { DriveLive() }
}

private extension DriveActivity.ContentState {
    var tone: Color { over ? Hud.red : near ? Hud.amber : Hud.silver }
    var distance: String { meters > 0 ? "\(meters)" : "" }
}

struct DriveLive: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: DriveActivity.self) { context in
            Board(state: context.state, stale: context.isStale)
                .padding(.horizontal, 18).padding(.vertical, 14)
                .activityBackgroundTint(Hud.base.opacity(0.72))
                .activitySystemActionForegroundColor(Hud.text)
        } dynamicIsland: { context in
            let s = context.state
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Badge(state: s, size: 74).padding(.leading, 4) }
                DynamicIslandExpandedRegion(.trailing) { Figures(state: s).frame(height: 74).padding(.trailing, 6) }
                DynamicIslandExpandedRegion(.bottom) { Lines(state: s, stale: context.isStale).padding(.horizontal, 6).padding(.top, 6) }
            } compactLeading: {
                Badge(state: s, size: 25)
            } compactTrailing: {
                Text(s.meters > 0 ? "\(s.meters)m" : s.speed.map { "\($0)" } ?? "--").font(Hud.figure(17)).foregroundStyle(s.tone).contentTransition(.numericText())
            } minimal: {
                Badge(state: s, size: 24)
            }
            .keylineTint(s.tone)
        }
    }
}

/// 有速限畫牌子，沒有就畫取締種類
private struct Badge: View {
    let state: DriveActivity.ContentState
    let size: CGFloat

    var body: some View {
        if state.limit > 0 { LimitSign(value: state.limit, size: size) } else {
            Image(state.icon.isEmpty ? "road" : state.icon).resizable().scaledToFit().foregroundStyle(state.tone).padding(size * 0.08).frame(width: size, height: size)
        }
    }
}

/// 時速，以及還有幾公尺
private struct Figures: View {
    let state: DriveActivity.ContentState

    var body: some View {
        VStack(alignment: .trailing, spacing: 0) {
            if state.meters > 0 { line("\(state.meters)", "公尺", 38, state.tone) }
            line(state.speed.map { "\($0)" } ?? "--", "km/h", state.meters > 0 ? 22 : 44, state.over ? Hud.red : Hud.text)
        }
        .frame(maxHeight: .infinity)
    }

    private func line(_ value: String, _ unit: String, _ size: CGFloat, _ color: Color) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(value).font(Hud.figure(size)).foregroundStyle(color).contentTransition(.numericText())
            Text(unit).font(.system(size: 13)).foregroundStyle(Hud.sub)
        }
        .lineLimit(1).minimumScaleFactor(0.7)
    }
}

private struct Lines: View {
    let state: DriveActivity.ContentState
    let stale: Bool

    private var title: String {
        if stale { return "已停止更新" }
        if !state.title.isEmpty { return state.title }
        return state.road.isEmpty ? "偵測中" : state.road
    }
    private var note: String {
        let slow = state.slow > 0 ? "慢車道 \(state.slow)" : ""
        return [state.title.isEmpty ? "" : state.road, slow, state.detail, state.next].filter { !$0.isEmpty }.joined(separator: "・")
    }

    private func icon(_ name: String, _ color: Color) -> some View {
        Image(systemName: name).font(.system(size: 13)).foregroundStyle(color).frame(width: 36, height: 36).background(.white.opacity(0.16), in: .circle)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if state.meters > 0 {
                Capsule().fill(.white.opacity(0.18)).frame(height: 4).overlay {
                    GeometryReader { g in Capsule().fill(state.tone).frame(width: max(4, g.size.width * (1 - Double(min(state.meters, 1000)) / 1000))) }
                }
            }
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.system(size: 16, weight: .semibold)).foregroundStyle(Hud.text)
                    if !note.isEmpty { Text(note).font(.system(size: 13)).foregroundStyle(Hud.sub) }
                }
                .lineLimit(1)
                Spacer(minLength: 0)
                if state.sound != 0 {
                    Button(intent: SoundIntent()) { icon(state.sound > 0 ? "speaker.wave.2.fill" : "speaker.slash.fill", state.sound > 0 ? Hud.text : Hud.amber) }
                        .buttonStyle(.plain).accessibilityLabel(state.sound > 0 ? "靜音" : "打開聲音")
                }
                Button(intent: StopIntent()) { icon("stop.fill", Hud.text) }.buttonStyle(.plain).accessibilityLabel("停止")
            }
        }
    }
}

/// 鎖定畫面
private struct Board: View {
    let state: DriveActivity.ContentState
    let stale: Bool

    var body: some View {
        VStack(spacing: 10) {
            HStack {
                Badge(state: state, size: 72)
                Spacer()
                Figures(state: state).frame(height: 72)
            }
            Lines(state: state, stale: stale)
        }
    }
}
