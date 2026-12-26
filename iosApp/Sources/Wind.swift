import MetalKit
import SwiftUI

/// 行駛頁的底：空氣由上往下吹，在車速數字前方受壓、順著流線形從兩側分開再合攏，後方留下霧。
/// 有車道時風從路面兩側過，標線才看得清楚。和安卓版的 Wind.kt 是同一套算式，兩邊要一起改。
struct Wind: UIViewRepresentable {
    /// 車速（km/h）；沒有車速時為 0，只剩緩慢飄動的霧
    var speed: Double
    /// 空氣的顏色，表示狀態
    var tone: UInt32
    /// 數字中心與路面的位置（點）
    var shape: RoadShape
    /// 行駛頁中央區塊在螢幕上的位置
    var origin: CGPoint
    var lanes: Bool
    /// 看不到時停在最後一格
    var paused: Bool

    func makeCoordinator() -> Painter { Painter() }

    func makeUIView(context: Context) -> MTKView {
        let view = MTKView(frame: .zero, device: Painter.device)
        view.autoResizeDrawable = false
        view.isOpaque = true
        view.backgroundColor = UIColor(Hud.base)
        view.clearColor = MTLClearColor(red: 0.05, green: 0.067, blue: 0.078, alpha: 1)
        view.preferredFramesPerSecond = 120
        view.delegate = context.coordinator
        view.isUserInteractionEnabled = false
        view.isAccessibilityElement = false
        return view
    }

    func updateUIView(_ view: MTKView, context: Context) {
        context.coordinator.want = self
        if view.isPaused != paused { view.isPaused = paused }
    }

    static func dismantleUIView(_ view: MTKView, coordinator: Painter) { view.isPaused = true }
}

@MainActor final class Painter: NSObject, MTKViewDelegate {
    /// 以這個比例的解析度繪製再放大；霧是柔的，看不出差別，畫的點少很多
    private static let shrink = 2.5
    /// 風速在這個車速到頂
    private static let full = 90.0
    /// 位移的循環長度，要是雜訊週期（512）的倍數
    private static let wrap = 2048.0

    static let device = MTLCreateSystemDefaultDevice()
    private static let queue = device?.makeCommandQueue()
    private static var pipeline: MTLRenderPipelineState?
    private static var asked = false

    var want: Wind?
    private var pace = 0.0
    private var drift = 3.0
    private var clear = 0.0
    private var tone = SIMD3<Float>(0.86, 0.92, 0.95)
    private var last = 0.0

    override init() {
        super.init()
        guard !Self.asked, let device = Self.device else { return }
        Self.asked = true
        device.makeLibrary(source: windSource, options: nil) { library, _ in
            guard let library else { return }
            let d = MTLRenderPipelineDescriptor()
            d.vertexFunction = library.makeFunction(name: "sheet")
            d.fragmentFunction = library.makeFunction(name: "wind")
            d.colorAttachments[0].pixelFormat = .bgra8Unorm
            let made = try? device.makeRenderPipelineState(descriptor: d)
            DispatchQueue.main.async { Self.pipeline = made }
        }
    }

    func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

    func draw(in view: MTKView) {
        let scale = view.window?.screen.scale ?? 3
        let small = CGSize(width: (view.bounds.width * scale / Self.shrink).rounded(.up), height: (view.bounds.height * scale / Self.shrink).rounded(.up))
        guard small.width > 0, small.height > 0, let w = want else { return }
        if view.drawableSize != small { view.drawableSize = small }
        let now = CACurrentMediaTime()
        let dt = last == 0 ? 0 : min(now - last, 0.1)
        last = now
        let live = !UIAccessibility.isReduceMotionEnabled
        let ease = live ? min(dt * 2.5, 1) : 1
        pace += (w.speed - pace) * ease
        clear += ((w.lanes ? 1 : 0) - clear) * ease
        let aim = SIMD3<Float>(Float(w.tone >> 16 & 255), Float(w.tone >> 8 & 255), Float(w.tone & 255)) / 255
        tone += (aim - tone) * Float(ease)
        let v = live ? min(max(pace / Self.full, 0), 1) : 0
        if live { drift = (drift + dt * (0.10 + v * 2.9)).truncatingRemainder(dividingBy: Self.wrap) }
        guard let pipeline = Self.pipeline, let pass = view.currentRenderPassDescriptor, let drawable = view.currentDrawable,
              let buffer = Self.queue?.makeCommandBuffer(), let pen = buffer.makeRenderCommandEncoder(descriptor: pass) else { return }
        let span = view.bounds.width
        let s = w.shape
        func part(_ x: CGFloat) -> Float { Float(x / span) }
        var u: [SIMD4<Float>] = [
            SIMD4(Float(small.width), Float(drift), Float(now.truncatingRemainder(dividingBy: 10_240)), Float(v)),
            SIMD4(part(w.origin.y + s.mid), Float(clear), 0, 0),
            SIMD4(tone, 0),
            SIMD4(part(w.origin.x + s.cx), part(w.origin.y + s.top), part(w.origin.y + s.bottom), part(s.half)),
        ]
        pen.setRenderPipelineState(pipeline)
        pen.setFragmentBytes(&u, length: MemoryLayout<SIMD4<Float>>.stride * u.count, index: 0)
        pen.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        pen.endEncoding()
        #if targetEnvironment(simulator) || DEMO
        buffer.addCompletedHandler { b in
            let spent = b.gpuEndTime - b.gpuStartTime
            DispatchQueue.main.async { MainActor.assumeIsolated { Bench.gpu += spent; Bench.winds += 1 } }
        }
        #endif
        buffer.present(drawable)
        buffer.commit()
    }
}

private let windSource = """
#include <metal_stdlib>
using namespace metal;

struct Uniforms {
    float4 flow;   // 寬度、位移、時間、風速
    float4 spot;   // 數字中心、有沒有車道
    float4 tone;
    float4 road;   // 中線、遠端、近端、近端的半寬
};
struct Spot { float4 position [[position]]; };

vertex Spot sheet(uint i [[vertex_id]]) {
    float2 p = float2((i << 1) & 2, i & 2);
    return { float4(p * 2.0 - 1.0, 0.0, 1.0) };
}

static float2 wrap(float2 p) { return p - 512.0 * floor(p / 512.0); }
static float hash(float2 p) {
    p = wrap(p);
    float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
static float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}
static float threads(float across, float along, float size, float shift, float weight, float d, float v) {
    float l = across * size + shift * 0.37;
    float id = floor(l);
    float x = fract(l) - 0.5;
    float a = hash(float2(id + 40.0, shift * 7.0 + 2.0));
    float s = noise(float2(id * 3.0 + 11.0, along * mix(2.8, 1.15, v) - d * (1.0 + 0.25 * floor(a * 4.0)) + a * 60.0));
    return smoothstep(0.48, 1.0, s) * exp(-x * x * 22.0) * weight * (0.35 + 0.65 * a);
}
// 畫出車道的地方：左右隨透視張開，邊緣漸淡
static float ground(float2 p, float4 road, float lanes) {
    float k = clamp((p.y - road.y) / max(road.z - road.y, 0.001), 0.0, 1.0);
    float side = road.w * (0.06 + 0.94 * k);
    return lanes * (1.0 - smoothstep(side, side + 0.07, abs(p.x - road.x))) * smoothstep(road.y - 0.05, road.y + 0.08, p.y) * (1.0 - smoothstep(road.z, road.z + 0.08, p.y));
}

fragment float4 wind(Spot at [[stage_in]], constant Uniforms &u [[buffer(0)]]) {
    float2 place = at.position.xy;
    float2 p = place / u.flow.x;
    float d = u.flow.y, t = u.flow.z, v = u.flow.w, centre = u.spot.x;
    float3 tone = u.tone.rgb;
    float2 q = p - float2(0.5, centre);
    // 前方短、後方長的流線形，線條順著它分開再合攏
    float y = q.y < 0.0 ? q.y / 0.46 : q.y / 0.62;
    float across = q.x / (1.0 + 1.15 * exp(-y * y) * exp(-q.x * q.x * 3.2));
    float r = length(q * float2(0.86, 1.15));
    float wide = q.x / (0.26 + 0.2 * max(q.y, 0.0));
    float tail = smoothstep(0.0, 0.9, q.y) * exp(-wide * wide);
    float sway = (noise(float2(p.x * 2.2, p.y * 1.5 - d * 0.5)) - 0.5) * (0.03 + 0.05 * v) * smoothstep(-0.2, 0.7, q.y);
    across += sway;
    float fog = 0.6 * noise(float2(across * 3.0 + 9.0, q.y * 1.1 - d * 0.5 + t * 0.05)) + 0.4 * noise(float2(across * 7.5, q.y * 2.1 - d * 0.75 + t * 0.1));
    fog = smoothstep(0.26, 0.95, fog);
    float haze = 0.6 * noise(float2(p.x * 2.4 + sway * 3.0, p.y * 1.9 - d * 0.25 + t * 0.05)) + 0.4 * noise(float2(p.x * 5.5 + sway * 6.0, p.y * 3.8 - d * 0.5));
    haze = smoothstep(0.25, 0.95, haze);
    float calm = smoothstep(0.08, 0.48, r);
    float lines = (threads(across, q.y, 26.0, 0.0, 1.0, d, v) + threads(across, q.y, 58.0, 1.0, 0.5, d, v)) * (1.0 - 0.85 * tail);
    float clear = ground(p, u.road, u.spot.y);
    lines *= 1.0 - 0.94 * clear;
    fog *= 1.0 - 0.7 * clear;
    haze *= 1.0 - 0.6 * clear;
    float2 nose = float2(q.x * 2.1, (q.y + 0.36) * 3.4);
    float3 c = mix(float3(0.075, 0.092, 0.105), float3(0.036, 0.046, 0.054), smoothstep(0.0, 1.9, p.y));
    float3 mist = mix(float3(0.74, 0.80, 0.83), tone, 0.95) * 0.95;
    c += mist * (fog * (0.13 + 0.22 * v) * mix(0.4, 1.0, calm) + haze * (0.10 + 0.07 * v) * mix(0.45, 1.0, calm) + tail * haze * (0.04 + 0.22 * v));
    c += mix(float3(1.0), tone, 0.8) * lines * calm * (0.02 + 0.36 * v);
    c += tone * exp(-dot(nose, nose)) * (0.03 + 0.22 * v) * (0.55 + 0.45 * fog);
    c *= mix(1.0, 0.52, smoothstep(centre + 0.29, centre + 0.84, p.y));
    c += (hash(place) - 0.5) / 170.0;
    return float4(clamp(c, 0.0, 1.0), 1.0);
}
"""
