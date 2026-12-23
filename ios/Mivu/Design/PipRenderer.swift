import CoreGraphics
import Foundation
import Metal
import simd

/// Draws Pip on the GPU: one skinned mesh in one draw call, painted by `PipShaders.metal` from the pose alone. Nothing is
/// loaded per frame and there are no textures, so his edges stay crisp at any size.
/// Made once and shared; a frame's data travels inside its own command buffer, so nothing here changes after `init`.
final class PipRenderer: @unchecked Sendable {
    /// Nil where Metal is missing; callers then keep the static picture.
    static let shared: PipRenderer? = {
        guard let device = MTLCreateSystemDefaultDevice(), let library = device.makeDefaultLibrary(),
              let url = Bundle.main.url(forResource: "pip", withExtension: "mesh", subdirectory: "Characters/pip"), let mesh = try? Data(contentsOf: url) else { return nil }
        return try? PipRenderer(device: device, library: library, mesh: mesh)
    }()

    /// `shared` once it has loaded, for a surface that wants him in its very first frame.
    @MainActor private(set) static var ready: PipRenderer?
    /// The first call reads his mesh and builds the pipelines, away from the main thread.
    @MainActor static func load() async -> PipRenderer? {
        if ready == nil { ready = await Task.detached { shared }.value }
        return ready
    }

    enum Failure: Error { case mesh, metal }

    let device: MTLDevice, queue: MTLCommandQueue, skeleton: PipSkeleton
    private let vertices: MTLBuffer, shapes: MTLBuffer, unposed: MTLBuffer, indices: MTLBuffer, count: Int, shapedCount: Int
    private let body: MTLRenderPipelineState, shadow: MTLRenderPipelineState, motes: MTLRenderPipelineState
    private let depth: MTLDepthStencilState, overlay: MTLDepthStencilState

    /// The poses his other bodies were sculpted in, in the file's order.
    private static let sculpted: [PipControls] = [.standing, .sitting, .asleep]

    /// `pip.mesh`: vertex, index, joint and shaped vertex counts, then the joints (parent, rest position), the vertices,
    /// the first of them again for each sculpted pose, and the indices.
    init(device: MTLDevice, library: MTLLibrary, mesh: Data) throws {
        let stride = 28, joint = 16, shapeStride = 32
        func word(_ at: Int) -> UInt32 { mesh.withUnsafeBytes { $0.loadUnaligned(fromByteOffset: at, as: UInt32.self) } }
        func number(_ at: Int) -> Float { Float(bitPattern: word(at)) }
        guard mesh.count > 16 else { throw Failure.mesh }
        let vertexCount = Int(word(0)), jointCount = Int(word(8))
        count = Int(word(4))
        shapedCount = Int(word(12))
        let start = 16 + jointCount * joint, shapeStart = start + vertexCount * stride, indexStart = shapeStart + Self.sculpted.count * shapedCount * shapeStride
        guard jointCount == PipJoint.allCases.count, mesh.count == indexStart + count * 2 else { throw Failure.mesh }
        let joints = (0..<jointCount).map { 16 + $0 * joint }
        let skeleton = PipSkeleton(parents: joints.map { Int(Int32(bitPattern: word($0))) }, rest: joints.map { SIMD3(number($0 + 4), number($0 + 8), number($0 + 12)) })

        self.skeleton = skeleton
        let undo = Self.sculpted.flatMap { pose in
            var posed = skeleton
            posed.pose(pose) { _, _, turn in turn }
            return posed.matrices(stretch: 0).map(\.inverse)
        }

        func buffer(_ at: Int, _ length: Int) -> MTLBuffer? { mesh.withUnsafeBytes { device.makeBuffer(bytes: $0.baseAddress! + at, length: length) } }
        func pipeline(_ name: String) throws -> MTLRenderPipelineState {
            let wanted = MTLRenderPipelineDescriptor()
            wanted.vertexFunction = library.makeFunction(name: name + "_vertex")
            wanted.fragmentFunction = library.makeFunction(name: name + "_fragment")
            wanted.rasterSampleCount = Self.samples
            wanted.depthAttachmentPixelFormat = .depth32Float
            let color = wanted.colorAttachments[0]!
            color.pixelFormat = .bgra8Unorm
            color.isBlendingEnabled = true
            (color.sourceRGBBlendFactor, color.destinationRGBBlendFactor) = (.sourceAlpha, .oneMinusSourceAlpha)
            (color.sourceAlphaBlendFactor, color.destinationAlphaBlendFactor) = (.one, .oneMinusSourceAlpha)
            return try device.makeRenderPipelineState(descriptor: wanted)
        }
        func depthState(writes: Bool) -> MTLDepthStencilState? {
            let wanted = MTLDepthStencilDescriptor()
            wanted.depthCompareFunction = writes ? .less : .always
            wanted.isDepthWriteEnabled = writes
            return device.makeDepthStencilState(descriptor: wanted)
        }
        guard let vertices = buffer(start, vertexCount * stride), let shapes = buffer(shapeStart, indexStart - shapeStart), let unposed = undo.withUnsafeBytes({ device.makeBuffer(bytes: $0.baseAddress!, length: $0.count) }), let indices = buffer(indexStart, count * 2), let queue = device.makeCommandQueue(),
              let depth = depthState(writes: true), let overlay = depthState(writes: false) else { throw Failure.metal }
        (self.device, self.vertices, self.shapes, self.unposed, self.indices, self.queue, self.depth, self.overlay) = (device, vertices, shapes, unposed, indices, queue, depth, overlay)
        (body, shadow, motes) = (try pipeline("pip"), try pipeline("blob"), try pipeline("mote"))
    }

    // MARK: - Drawing

    /// These mirror the structs in `PipShaders.metal`.
    private struct Face {
        var lid: SIMD2<Float>, smile: SIMD2<Float>, brow: SIMD2<Float>, browTilt: SIMD2<Float>, gaze: SIMD2<Float>
        var wide: Float, open: Float, mood: Float, round: Float, blush: Float, adore: Float, dark: Float
    }
    private struct Scene { var view: simd_float4x4, light: SIMD4<Float>, face: Face }
    private struct Mote { var at: SIMD4<Float>, look: SIMD4<Float> }

    static let samples = 4
    /// The multisampled targets only ever live in the GPU's tile memory, so they cost no RAM.
    #if targetEnvironment(simulator)
    private static let transient = MTLStorageMode.private
    #else
    private static let transient = MTLStorageMode.memoryless
    #endif

    /// Draws one frame. `frame` is the part of his world to show, in model units with y up.
    func draw(_ motion: PipMotion, frame: CGRect, dark: Bool, target: MTLTexture, multisampled: MTLTexture, depth depthTexture: MTLTexture, background: MTLClearColor = MTLClearColor(), in commands: MTLCommandBuffer) {
        let pass = MTLRenderPassDescriptor()
        let color = pass.colorAttachments[0]!
        (color.texture, color.resolveTexture, color.loadAction, color.storeAction, color.clearColor) = (multisampled, target, .clear, .multisampleResolve, background)
        (pass.depthAttachment.texture, pass.depthAttachment.loadAction, pass.depthAttachment.storeAction, pass.depthAttachment.clearDepth) = (depthTexture, .clear, .dontCare, 1)
        guard let encoder = commands.makeRenderCommandEncoder(descriptor: pass) else { return }
        let c = motion.controls, skeleton = motion.skeleton
        var scene = Scene(view: Self.camera(frame), light: SIMD4(-0.40, 0.70, 0.85, 0),
                          face: Face(lid: [c.lidLeft, c.lidRight], smile: [c.smileLeft, c.smileRight], brow: [c.browLeft, c.browRight], browTilt: [c.worry, c.worry], gaze: [c.gazeX, c.gazeY],
                                     wide: c.wide, open: max(0, c.mouthOpen), mood: c.mood, round: c.round, blush: c.blush, adore: c.adore, dark: dark ? 1 : 0))
        encoder.setVertexBytes(&scene, length: MemoryLayout<Scene>.stride, index: 2)
        encoder.setFragmentBytes(&scene, length: MemoryLayout<Scene>.stride, index: 2)

        encoder.setDepthStencilState(overlay)
        let hips = skeleton[.hips].at, chest = skeleton[.chest].at, spread = 1.05 + 0.5 * abs(chest.x - hips.x) + 0.45 * c.fours + 0.35 * c.curled, near = 1 - 0.45 * min(1, c.air)
        var blob = SIMD4<Float>((hips.x + chest.x) / 2, (hips.z + chest.z) / 2 + 0.15, spread * near, 0.85 * near)
        encoder.setRenderPipelineState(shadow)
        encoder.setVertexBytes(&blob, length: MemoryLayout.size(ofValue: blob), index: 3)
        encoder.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)

        encoder.setDepthStencilState(depth)
        encoder.setRenderPipelineState(body)
        encoder.setVertexBuffer(vertices, offset: 0, index: 0)
        encoder.setVertexBuffer(shapes, offset: 0, index: 3)
        encoder.setVertexBuffer(unposed, offset: 0, index: 4)
        var blend = Self.blend(c), shaped = SIMD2(UInt32(shapedCount), UInt32(PipJoint.allCases.count))
        encoder.setVertexBytes(&blend, length: MemoryLayout.size(ofValue: blend), index: 5)
        encoder.setVertexBytes(&shaped, length: MemoryLayout.size(ofValue: shaped), index: 6)
        var raised = simd_clamp(1 - SIMD2(c.gripLeft, c.gripRight), .zero, .one)
        encoder.setVertexBytes(&raised, length: MemoryLayout.size(ofValue: raised), index: 7)
        let bones = skeleton.matrices(stretch: c.stretch)
        bones.withUnsafeBytes { encoder.setVertexBytes($0.baseAddress!, length: $0.count, index: 1) }
        encoder.drawIndexedPrimitives(type: .triangle, indexCount: count, indexType: .uint16, indexBuffer: indices, indexBufferOffset: 0)

        let floating = motion.particles.prefix(32).map { Self.mote($0, head: skeleton[.head].at) }
        if !floating.isEmpty {
            encoder.setDepthStencilState(overlay)
            encoder.setRenderPipelineState(motes)
            floating.withUnsafeBytes { encoder.setVertexBytes($0.baseAddress!, length: $0.count, index: 0) }
            encoder.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4, instanceCount: floating.count)
        }
        encoder.endEncoding()
    }

    /// How much of each sculpted body shows. Halfway between two bodies is neither, so the change happens inside a few fast frames.
    private static func blend(_ c: PipControls) -> SIMD4<Float> {
        let wish = simd_max(SIMD3(c.fours, c.seated, c.curled), .zero), any = min(max((wish.sum() - 0.5) / 0.3, 0), 1)
        let sharp = wish * wish * wish, share = sharp / max(sharp.sum(), 0.001) * any * any * (3 - 2 * any)
        return SIMD4(share, 0)
    }

    /// A long lens a little above him: depth without distortion.
    private static func camera(_ frame: CGRect) -> simd_float4x4 {
        let distance: Float = 26, near: Float = 16, far: Float = 36, zoom = 2 * distance / Float(frame.height), wide = 2 * distance / Float(frame.width)
        let lens = simd_float4x4(columns: (SIMD4(wide, 0, 0, 0), SIMD4(0, zoom, 0, 0), SIMD4(0, 0, far / (near - far), -1), SIMD4(0, 0, near * far / (near - far), 0)))
        var back = matrix_identity_float4x4, aim = matrix_identity_float4x4
        back.columns.3 = SIMD4(0, 0, -distance, 1)
        aim.columns.3 = SIMD4(-Float(frame.midX), -Float(frame.midY), 0, 1)
        return lens * back * simd_float4x4(spin(5.7, .right)) * aim
    }

    private static func mote(_ particle: PipMotion.Particle, head: SIMD3<Float>) -> Mote {
        let t = particle.age / particle.life, n = Float(particle.index % 4), side = particle.side
        switch particle.kind {
        case .heart:
            let grow = min(1, t * 6) * (1 + 0.25 * max(0, 1 - abs(t * 6 - 1)))
            return Mote(at: SIMD4(head.x + side * (0.85 + 0.22 * n) + 0.10 * sin(t * 7 + n * 2), head.y + 1.0 + 0.2 * n + 1.3 * t, head.z + 1, (0.30 + 0.05 * n) * grow),
                        look: SIMD4(0, 0.25 * sin(t * 6 + n) - side * 0.15, min(1, (1 - t) * 3), 0))
        case .dust:
            return Mote(at: SIMD4(head.x + side * (0.6 + 0.7 * t), 0.14 + 0.10 * t, 0.6, 0.20 + 0.30 * t), look: SIMD4(1, 0, 0.55 * (1 - t), 0))
        case .zed:
            return Mote(at: SIMD4(head.x + 0.55 + 0.55 * t + 0.08 * sin(t * 9), head.y + 1.5 + 1.2 * t, head.z, 0.16 + 0.26 * t), look: SIMD4(2, -0.12 + 0.2 * sin(t * 5), min(1, t * 5) * min(1, (1 - t) * 2.5), 0))
        }
    }

    // MARK: - Targets

    func texture(_ width: Int, _ height: Int, _ format: MTLPixelFormat, samples: Int = PipRenderer.samples) -> MTLTexture? {
        let wanted = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: format, width: width, height: height, mipmapped: false)
        wanted.usage = .renderTarget
        if samples > 1 {
            (wanted.textureType, wanted.sampleCount, wanted.storageMode) = (.type2DMultisample, samples, Self.transient)
        }
        return device.makeTexture(descriptor: wanted)
    }

    /// One frame as a picture, for previews, tests and the static art.
    func image(of motion: PipMotion, frame: CGRect, height: Int, dark: Bool = false, background: MTLClearColor = MTLClearColor()) -> CGImage? {
        let width = Int((CGFloat(height) * frame.width / frame.height).rounded())
        guard let target = texture(width, height, .bgra8Unorm, samples: 1), let color = texture(width, height, .bgra8Unorm), let depth = texture(width, height, .depth32Float),
              let commands = queue.makeCommandBuffer() else { return nil }
        draw(motion, frame: frame, dark: dark, target: target, multisampled: color, depth: depth, background: background, in: commands)
        commands.commit()
        commands.waitUntilCompleted()
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        target.getBytes(&pixels, bytesPerRow: width * 4, from: MTLRegionMake2D(0, 0, width, height), mipmapLevel: 0)
        guard let space = CGColorSpace(name: CGColorSpace.sRGB), let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4, space: space,
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue), provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }
}
