import Metal
import QuartzCore
import Shared

final class OngekiMetalRenderer {
    private let queue: MTLCommandQueue
    private let art: OngekiArt
    private var msaa: MTLTexture?
    private var batches = [Int32]()
    private var buffers = [MTLBuffer?](repeating: nil, count: 3)
    private var slot = 0
    private let available = DispatchSemaphore(value: 3)

    init?(art: OngekiArt) {
        guard let queue = art.device.makeCommandQueue() else { return nil }
        self.queue = queue
        self.art = art
    }

    nonisolated static func pipelines(device: MTLDevice) throws -> [MTLRenderPipelineState] {
        let library = try device.makeLibrary(source: shader, options: nil)
        let descriptor = MTLRenderPipelineDescriptor()
        descriptor.vertexFunction = library.makeFunction(name: "stageVertex")
        descriptor.fragmentFunction = library.makeFunction(name: "stagePixel")
        descriptor.rasterSampleCount = 4
        let target = descriptor.colorAttachments[0]!
        target.pixelFormat = .bgra8Unorm
        target.isBlendingEnabled = true
        target.sourceRGBBlendFactor = .one
        target.sourceAlphaBlendFactor = .one
        return try [MTLBlendFactor.oneMinusSourceAlpha, .one].map { destination in
            target.destinationRGBBlendFactor = destination
            target.destinationAlphaBlendFactor = destination
            return try device.makeRenderPipelineState(descriptor: descriptor)
        }
    }

    func draw(layer: CAMetalLayer, stage: IosOngekiStage, time: Float, settings: ChuniChartPreviewSettings, scale: Float) {
        guard layer.drawableSize.width > 0, layer.drawableSize.height > 0,
              let command = queue.makeCommandBuffer(), let drawable = layer.nextDrawable() else { return }
        let width = drawable.texture.width
        let height = drawable.texture.height
        if msaa?.width != width || msaa?.height != height {
            let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm,
                width: width, height: height, mipmapped: false)
            d.textureType = .type2DMultisample
            d.sampleCount = 4
            d.storageMode = .memoryless
            d.usage = .renderTarget
            msaa = art.device.makeTexture(descriptor: d)
        }
        guard let msaa else { return }
        stage.prepare(time: time, speed: settings.ongekiSpeed, scale: scale, mirror: settings.mirror,
                      effects: settings.showHitEffects, judge: settings.showJudge,
                      position: Int32(settings.judgePosition), stealth: settings.stealthField)
        let bytes = Int(stage.vertexBytes)
        let words = Int(stage.batchBytes) / 4
        guard bytes > 0, words > 0 else { return }
        available.wait()
        var submitted = false
        defer { if !submitted { available.signal() } }
        if (buffers[slot]?.length ?? 0) < bytes {
            buffers[slot] = art.device.makeBuffer(length: max(262144, bytes * 2), options: .storageModeShared)
        }
        guard let buffer = buffers[slot] else { return }
        if batches.count < words { batches = [Int32](repeating: 0, count: words * 2) }
        let copied = batches.withUnsafeMutableBytes { raw in
            stage.writeFrame(vertices: buffer.contents(), vertexCapacity: Int32(buffer.length),
                             batches: raw.baseAddress!, batchCapacity: Int32(raw.count))
        }
        guard copied else { return }
        let pass = MTLRenderPassDescriptor()
        let color = pass.colorAttachments[0]!
        color.texture = msaa
        color.resolveTexture = drawable.texture
        color.loadAction = .dontCare
        color.storeAction = .multisampleResolve
        guard let encoder = command.makeRenderCommandEncoder(descriptor: pass) else { return }
        encoder.setVertexBuffer(buffer, offset: 0, index: 0)
        var viewport = SIMD2<Float>(608, 608 / stage.aspectRatio)
        encoder.setVertexBytes(&viewport, length: 8, index: 1)
        var start = 0
        var mode = -1
        var clip = SIMD2<Int>(-1, -1)
        var previousStops = -1
        batches.withUnsafeBufferPointer { batch in
            for i in stride(from: 0, to: words, by: 10) {
                let count = Int(batch[i])
                if mode != Int(batch[i + 2]) {
                    mode = Int(batch[i + 2])
                    encoder.setRenderPipelineState(art.pipelines[mode])
                }
                let next = SIMD2(Int(batch[i + 3]), Int(batch[i + 4]))
                if clip != next {
                    clip = next
                    let top = Int((Float(clip.x * height) / viewport.y).rounded())
                    let bottom = clip.y == 0 ? height : Int((Float(clip.y * height) / viewport.y).rounded())
                    encoder.setScissorRect(MTLScissorRect(x: 0, y: top, width: width, height: bottom - top))
                }
                let stops = Int(batch[i + 5])
                if stops != 0 || previousStops != 0 {
                    encoder.setFragmentBytes(batch.baseAddress! + i + 5, length: 20, index: 0)
                    previousStops = stops
                }
                encoder.setFragmentTexture(art.textures[Int(batch[i + 1])], index: 0)
                encoder.drawPrimitives(type: .triangle, vertexStart: start, vertexCount: count)
                start += count
            }
        }
        encoder.endEncoding()
        command.present(drawable)
        command.addCompletedHandler { [available] _ in available.signal() }
        slot = (slot + 1) % buffers.count
        submitted = true
        command.commit()
    }

    nonisolated private static let shader = """
    #include <metal_stdlib>
    using namespace metal;
    struct Vertex { packed_float3 xyw; packed_float2 uv; uint color; };
    struct Varying { float4 position [[position]]; float2 uv; float4 tint; };
    float4 unpackARGB(uint c) {
        return float4((c >> 16) & 255, (c >> 8) & 255, c & 255, c >> 24) / 255.0f;
    }
    vertex Varying stageVertex(const device Vertex *vertices [[buffer(0)]],
                               constant float2 &size [[buffer(1)]], uint index [[vertex_id]]) {
        Vertex p = vertices[index];
        float w = p.xyw.z;
        float2 pos = (float2(p.xyw.x, p.xyw.y) * 2.0f / size - w) * float2(1, -1);
        return { float4(pos, 0, w), float2(p.uv), unpackARGB(p.color) };
    }
    fragment float4 stagePixel(Varying v [[stage_in]], texture2d<float> image [[texture(0)]],
                               constant uint *stops [[buffer(0)]]) {
        constexpr sampler linearSampler(coord::normalized, address::clamp_to_edge, filter::linear);
        if (stops[0] > 1) {
            float at = saturate(v.uv.x) * float(stops[0] - 1);
            uint i = min(uint(at), stops[0] - 2);
            float4 c = mix(unpackARGB(stops[1+i]), unpackARGB(stops[2+i]), at - float(i));
            c.a *= v.tint.a;
            return float4(c.rgb * c.a, c.a);
        }
        return image.sample(linearSampler, v.uv) * float4(v.tint.rgb * v.tint.a, v.tint.a);
    }
    """
}
