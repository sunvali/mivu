import UIKit

/// Shows `PipMotion`: advances it once per display refresh and has `PipRenderer` draw the frame. Nothing runs while he is still.
final class PipRigView: UIView {
    private(set) var motion: PipMotion
    var isDark = false { didSet { if isDark != oldValue { show() } } }
    /// Live means breathing, blinking and able to play; a still Pip only shows the pose he was given.
    private(set) var isLive = false
    private let renderer: PipRenderer
    private let metal = CAMetalLayer()
    private var color: MTLTexture?, depth: MTLTexture?
    private var link: CADisplayLink?
    private var completion: ((Bool) -> Void)?

    init(renderer: PipRenderer) {
        self.renderer = renderer
        motion = PipMotion(skeleton: renderer.skeleton)
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        metal.device = renderer.device
        metal.pixelFormat = .bgra8Unorm
        metal.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
        metal.isOpaque = false
        layer.addSublayer(metal)
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    // MARK: - Direction

    func rest(on stance: PipMotion.Stance) {
        finish(false)
        motion.rest(on: stance)
        setNeedsLayout()
        show()
    }

    /// Stops all movement and holds one pose.
    func hold(_ pose: PipControls) {
        stop()
        motion.hold(pose)
        show()
    }

    func start() {
        guard !isLive else { return }
        isLive = true
        let link = CADisplayLink(target: Tick(self), selector: #selector(Tick.tick))
        link.add(to: .main, forMode: .common)
        self.link = link
        pace()
    }

    func stop() {
        isLive = false
        link?.invalidate()
        link = nil
        finish(false)
    }

    /// Calls back once: true when the gesture played out, false when something else took over. A loop only ever ends that way.
    func play(_ gesture: PipGesture, completion: @escaping (Bool) -> Void) {
        finish(false)
        self.completion = completion
        start()
        motion.play(gesture)
        pace()
    }

    func look(at point: CGPoint?) { motion.look(at: point) }
    func blink(double: Bool = false) { motion.blink(double: double) }

    private func finish(_ done: Bool) {
        let completion = completion
        self.completion = nil
        completion?(done)
    }

    // MARK: - Frames

    fileprivate func advance(_ seconds: TimeInterval) {
        let wasPlaying = motion.isPlaying
        motion.advance(seconds)
        show()
        guard wasPlaying, !motion.isPlaying else { return }
        pace()
        finish(true)
    }

    /// Full rate for a performance; loops, breath and drift are slow enough for less, and a sleeper needs least of all.
    private func pace() {
        let rate: Float = motion.isPerforming ? 60 : motion.isAsleep ? 20 : 30
        link?.preferredFrameRateRange = CAFrameRateRange(minimum: rate / 2, maximum: rate, preferred: rate)
    }

    /// The part of his world each stance fills its view with, in model units with y up. Raised paws, hops and hearts reach past it.
    static func frame(for stance: PipMotion.Stance) -> CGRect {
        switch stance {
        case .sitting: CGRect(x: -2.39, y: -0.24, width: 4.05, height: 4.6)
        case .presenting: CGRect(x: -2.30, y: -0.24, width: 4.93, height: 5.6)
        // Coach cuts him off at the composer he leans on.
        case .peeking: CGRect(x: -2.05, y: 1.39, width: 3.95, height: 4.1)
        }
    }

    /// What the layer covers: the frame, and room for what reaches past it.
    private var stage: CGRect {
        let frame = Self.frame(for: motion.stance), sides = 0.9, above = 1.5
        let below = motion.stance == .peeking ? 0 : 0.2
        return CGRect(x: frame.minX - sides, y: frame.minY - below, width: frame.width + 2 * sides, height: frame.height + below + above)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let frame = Self.frame(for: motion.stance), stage = stage
        let scale = min(bounds.width / frame.width, bounds.height / frame.height)
        let left = (bounds.width - frame.width * scale) / 2
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        metal.contentsScale = traitCollection.displayScale
        metal.frame = CGRect(x: left + (stage.minX - frame.minX) * scale, y: bounds.height - (stage.maxY - frame.minY) * scale, width: stage.width * scale, height: stage.height * scale)
        metal.drawableSize = CGSize(width: (metal.frame.width * metal.contentsScale).rounded(), height: (metal.frame.height * metal.contentsScale).rounded())
        CATransaction.commit()
        show(atOnce: true)
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        show(atOnce: true)
    }

    /// `atOnce` puts the frame on screen together with the layout around it, so a Pip that just arrived is never blank.
    private func show(atOnce: Bool = false) {
        let width = Int(metal.drawableSize.width), height = Int(metal.drawableSize.height)
        // iOS refuses GPU work from the background.
        guard window != nil, width > 1, height > 1, UIApplication.shared.applicationState != .background else { return }
        if color?.width != width || color?.height != height {
            (color, depth) = (renderer.texture(width, height, .bgra8Unorm), renderer.texture(width, height, .depth32Float))
        }
        guard let color, let depth, let drawable = metal.nextDrawable(), let commands = renderer.queue.makeCommandBuffer() else { return }
        renderer.draw(motion, frame: stage, dark: isDark, target: drawable.texture, multisampled: color, depth: depth, in: commands)
        metal.presentsWithTransaction = atOnce
        if atOnce {
            commands.commit()
            commands.waitUntilScheduled()
            drawable.present()
        } else {
            commands.present(drawable)
            commands.commit()
        }
    }

    /// A display link keeps its target alive, so it must not hold the view.
    @MainActor private final class Tick: NSObject {
        weak var rig: PipRigView?
        private var last: TimeInterval?
        init(_ rig: PipRigView) { self.rig = rig }
        @objc func tick(_ link: CADisplayLink) {
            guard let rig else { link.invalidate(); return }
            rig.advance(link.timestamp - (last ?? link.timestamp - link.duration))
            last = link.timestamp
        }
    }
}
