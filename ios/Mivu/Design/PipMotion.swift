import CoreGraphics
import Foundation
import simd

/// Brings Pip to life. A gesture's beats become one smooth target curve; every control chases it on its own
/// spring, so parts arrive one after another and a new gesture picks up the momentum of the old one. Ears, tail and scarf
/// hang on springs of their own and only follow the body. Pure and deterministic: the same steps give the same frames.
struct PipMotion {
    /// What Pip does when no gesture asks for more.
    enum Stance: Equatable { case sitting, peeking, presenting }

    /// This frame, ready to draw: the pose with everything that never stops moving added, and the bones it puts where.
    private(set) var controls = PipControls()
    private(set) var skeleton: PipSkeleton
    private(set) var particles: [Particle] = []
    private(set) var stance = Stance.sitting
    private(set) var isAsleep = false
    /// True until the current one-shot has played its last beat; a loop never ends on its own.
    private(set) var isPlaying = false
    /// A one-shot moves fast; loops breathe along like rest does.
    var isPerforming: Bool { isPlaying && gesture?.loops == false }

    private var value = PipControls(), speed = PipControls.zero
    private var curve = Curve(still: PipControls())
    private var beats: [PipGesture.Beat] = []
    private var gesture: PipGesture?
    private var time: TimeInterval = 0, life: TimeInterval = 0
    private var attention: CGPoint?
    private var blinks: [TimeInterval] = []
    private var air: Float = 0, climb: Float = 0
    private var loose = Loose()

    init(skeleton: PipSkeleton, stance: Stance = .sitting) {
        self.skeleton = skeleton
        rest(on: stance)
    }

    // MARK: - Direction

    /// Snaps to a resting stance: a new surface, or a Pip coming back on screen.
    mutating func rest(on stance: Stance) {
        self.stance = stance
        isAsleep = false
        hold(PipControls())
    }

    /// Holds one pose with nothing moving, for Reduce Motion and exported art.
    mutating func hold(_ pose: PipControls) {
        value = pose.resolved(on: base)
        speed = .zero
        curve = Curve(still: value)
        (beats, gesture, isPlaying, attention, blinks) = ([], nil, false, nil, [])
        (air, climb, loose, time, particles) = (0, 0, Loose(), 0, [])
        controls = value
        skeleton.pose(value) { _, _, turn in turn }
    }

    mutating func play(_ gesture: PipGesture) {
        if gesture.wakes { isAsleep = false }
        unwind()
        let from = curve.sample(time)
        self.gesture = gesture
        // The last beat of a sleep is the sleeping pose itself, on the stance it will rest on.
        var spun: Float = 0
        beats = gesture.beats.map { beat in
            var beat = beat
            spun += beat.spin * 360
            beat.pose = beat.pose.resolved(on: base)
            beat.pose.turn += spun
            beat.pose.yaw += spun
            return beat
        }
        // People blink when they turn their head, and it hides the hard part of the turn.
        if let turn = beats.first(where: { $0.at > 0.05 }), abs(turn.pose.yaw - value.yaw) > 28, turn.pose.lidLeft < 0.5, turn.pose.smileLeft < 0.5 { blink(after: 0.04) }
        curve = Curve(from: from, beats: beats, loops: gesture.loops)
        attention = nil
        time = 0
        isPlaying = true
    }

    /// A whole spin ends facing the way it began; this forgets the turns, so nothing has to unwind them.
    private mutating func unwind() {
        let turns = (value.turn / 360).rounded() * 360
        guard turns != 0 else { return }
        value.turn -= turns
        value.yaw -= turns
        curve.shift(by: -turns)
    }

    /// Eyes go first and the head follows a little; nil hands them back to the pose.
    mutating func look(at point: CGPoint?) { attention = point }

    mutating func blink(double: Bool = false, after delay: TimeInterval = 0) {
        blinks = [life + delay] + (double ? [life + delay + 0.24] : [])
    }

    private var base: PipControls { isAsleep ? .asleep : stance == .peeking ? .peeking : stance == .presenting ? .presenting : .sitting }

    // MARK: - Time

    /// Moves everything on by `seconds`. Fixed small steps keep the springs stable however uneven the frames are.
    mutating func advance(_ seconds: TimeInterval) {
        let steps = max(1, Int((min(seconds, 0.1) * 120).rounded()))
        for _ in 0..<steps { step(min(seconds, 0.1) / Double(steps)) }
    }

    private mutating func step(_ dt: TimeInterval) {
        let before = curve.wrap(time)
        time += dt
        life += dt
        let now = curve.wrap(time)
        for beat in beats where now >= before ? (beat.at > before && beat.at <= now) : (beat.at > before || beat.at <= now) { perform(beat) }
        if let gesture, !gesture.loops, isPlaying, time >= gesture.duration {
            isPlaying = false
            unwind()
            if gesture.sleeps { isAsleep = true }
        }

        let h = Float(dt), fours = value.fours
        for i in 0..<PipControls.count {
            let spring = Self.springs[i]
            var goal = curve.sample(time + spring.lead, channel: i)
            if let attention { goal += Self.follow(attention, channel: i, from: goal) }
            speed[i] += (spring.stiffness * (goal - value[i]) - spring.damping * speed[i]) * h
            value[i] += speed[i] * h
        }
        // Dropping onto his front paws: the weight arrives, the head dips after it.
        if value.fours > 0.6, fours <= 0.6, speed.fours > 0 { speed.y -= 1.5; speed.nod += 60; speed.stretch -= 0.5 }
        fly(h)
        settle(h)
        particles = particles.compactMap { $0.aged(h) }
        if isAsleep, Int(life / 1.6) != Int((life - dt) / 1.6) { emit(.zed, 1) }
    }

    private mutating func perform(_ beat: PipGesture.Beat) {
        if beat.hop > 0, air == 0 {
            climb = (2 * Self.gravity * beat.hop).squareRoot()
            speed.stretch += climb * 0.42
        }
        if beat.hearts > 0 { emit(.heart, beat.hearts) }
        if beat.blinks { blink() }
    }

    private static let gravity: Float = 15

    /// A hop is a real jump: thrown up, pulled down, and the landing goes into the legs and the body.
    private mutating func fly(_ h: Float) {
        guard climb != 0 || air > 0 else { return }
        climb -= Self.gravity * h
        air += climb * h
        guard air <= 0 else { return }
        let hit = -climb
        (air, climb) = (0, 0)
        speed.y -= hit * 0.95
        speed.stretch -= hit * 0.50
        speed.nod += hit * 16
        if hit > 1.8 { emit(.dust, 2) }
    }

    private mutating func emit(_ kind: Particle.Kind, _ count: Int) {
        for n in 0..<count { particles.append(Particle(kind: kind, index: particles.count + n, side: n % 2 == 0 ? 1 : -1)) }
    }

    /// Small things in the air: rising hearts, a puff under a landing, a sleeper's z.
    struct Particle {
        enum Kind { case heart, dust, zed }
        let kind: Kind, index: Int, side: Float
        var age: Float = 0
        var life: Float { kind == .dust ? 0.45 : kind == .heart ? 1.5 : 2.6 }
        func aged(_ time: Float) -> Particle? {
            var older = self
            older.age += time
            return older.age < life ? older : nil
        }
    }

    // MARK: - Follow-through

    /// Parts nothing steers. The end of each is a weight on a spring that lags, swings past and settles.
    private struct Loose {
        var ends: [PipJoint: (at: SIMD3<Float>, speed: SIMD3<Float>)] = [:]
        /// How stiff, how damped, and how far it may stray in degrees.
        private static func feel(_ joint: PipJoint) -> (rate: Float, settle: Float, limit: Float) {
            switch joint {
            case .earLeft, .earRight: (30, 0.38, 13)
            case .earTipLeft, .earTipRight: (22, 0.30, 34)
            case .scarfA: (13, 0.24, 60)
            case .scarfB: (11, 0.24, 60)
            case .tail1: (17, 0.60, 20)
            case .tail2: (15, 0.55, 20)
            case .tail3: (13.5, 0.50, 22)
            case .tail4: (12, 0.46, 22)
            default: (11, 0.42, 24)
            }
        }

        mutating func follow(_ joint: PipJoint, _ bone: PipSkeleton.Bone, _ turn: simd_quatf, _ arm: SIMD3<Float>, _ h: Float) -> simd_quatf {
            let want = turn.act(arm), goal = bone.at + want, length = simd_length(arm)
            guard var end = ends[joint], simd_distance(end.at, goal) < 2 else { ends[joint] = (goal, .zero); return turn }
            let feel = Self.feel(joint)
            end.speed += (feel.rate * feel.rate * (goal - end.at) - 2 * feel.settle * feel.rate * end.speed) * h
            var way = simd_normalize(end.at + end.speed * h - bone.at)
            let straight = want / length, angle = acos(min(1, max(-1, simd_dot(way, straight)))), limit = feel.limit.radians
            if angle > limit { way = simd_normalize(simd_mix(straight, way, SIMD3(repeating: limit / angle))) }
            let at = bone.at + way * length
            end.speed = (at - end.at) / h
            end.at = at
            ends[joint] = end
            return simd_quatf(from: straight, to: way) * turn
        }
    }

    /// Springs, plus what never stops in something alive: breath, a drifting balance, darting eyes, a slow tail.
    private mutating func settle(_ h: Float) {
        var c = value
        let t = Float(life), slow: Float = isAsleep ? 0.62 : 1, awake: Float = isAsleep ? 0 : 1
        c.breath = (0.5 - 0.5 * cos(t * 1.75 * slow - 0.5 * sin(t * 1.75 * slow))) * (isAsleep ? 1.8 : 1)
        let sway = 0.6 * sin(t * 0.83) + 0.4 * sin(t * 1.31 + 1)
        c.x += 0.035 * sway * awake
        c.roll += 1.1 * sway * awake
        c.side -= 1.3 * sway * awake
        c.y += 0.012 * c.breath * awake
        c.tilt += (1.3 * sin(t * 0.71 + 2) + 0.7 * sin(t * 1.57)) * awake
        c.yaw += (2.2 * sin(t * 0.53) + 1.2 * sin(t * 1.13 + 0.7)) * awake
        c.nod += (0.9 * sin(t * 0.61 + 1) - 0.8 * c.breath) * awake
        c.armLeft += 2 * c.breath * awake
        c.armRight += 2 * c.breath * awake
        c.tailYaw += (7 * sin(t * 1.12) + 3 * sin(t * 0.43)) * (isAsleep ? 0.15 : 1)
        // A wag starts at the tail and ends in the hips; laughter bounces him from the belly.
        let wag = c.wag * sin(t * 19)
        c.tailYaw += 24 * wag
        c.twist -= 5 * wag
        c.roll += 1.6 * wag
        let shake = c.laugh * abs(sin(t * 15))
        c.y += 0.05 * shake
        c.stretch += 0.022 * shake
        c.nod -= 3.5 * shake
        c.tailCurl += 1.4 * sin(t * 1.12 - 0.9) * (isAsleep ? 0.3 : 1)
        let dart = Self.dart(life)
        c.gazeX += dart.x * awake
        c.gazeY += dart.y * awake
        c.air = air
        let shut = blinks.map { Self.lid(life - $0) }.max() ?? 0
        if blinks.allSatisfy({ life - $0 > 0.3 }) { blinks = [] }
        c.lidLeft = max(c.lidLeft, shut)
        c.lidRight = max(c.lidRight, shut)
        c.browLeft -= shut * 0.03
        c.browRight -= shut * 0.03
        controls = c
        let rest = skeleton.rest
        var loose = loose
        skeleton.pose(c) { joint, bone, turn in
            let next = joint.rawValue + 1
            let arm: SIMD3<Float> = switch joint {
            case .earLeft, .earRight, .tail1, .tail2, .tail3, .tail4: rest[next] - rest[joint.rawValue]
            case .earTipLeft: SIMD3(-0.3, 0.55, 0)
            case .earTipRight: SIMD3(0.3, 0.55, 0)
            case .scarfA: SIMD3(-0.6, -0.05, 0)
            case .scarfB: SIMD3(-0.33, -0.52, 0.04)
            default: SIMD3(0, 0, -0.5)
            }
            return loose.follow(joint, bone, turn, arm, h)
        }
        self.loose = loose
    }

    /// Eyes never hold still: every second or so they jump a little, then rest.
    private static func dart(_ life: TimeInterval) -> SIMD2<Float> {
        let beat = life / 1.3 + 0.35 * sin(life * 0.9), n = Float(beat.rounded(.down))
        func noise(_ x: Float) -> Float { let v = sin(x) * 43758.55; return (v - v.rounded(.down)) * 2 - 1 }
        return SIMD2(0.13 * noise(n * 12.98), 0.09 * noise(n * 78.23))
    }

    /// Lids drop in 60 ms, rest a moment and open slower.
    private static func lid(_ age: TimeInterval) -> Float {
        if age < 0 || age > 0.24 { return 0 }
        if age < 0.06 { return Float(age / 0.06) }
        if age < 0.09 { return 1 }
        let open = Float((age - 0.09) / 0.15)
        return (1 - open) * (1 - open)
    }

    private static func follow(_ point: CGPoint, channel: Int, from goal: Float) -> Float {
        switch channel {
        case gazeX: Float(point.x) - goal
        case gazeY: -Float(point.y) - goal
        case yaw: Float(point.x) * 22
        case nod: Float(point.y) * 16
        case tilt: Float(point.x) * 4
        default: 0
        }
    }
    private static let gazeX = PipControls.index(\.gazeX), gazeY = PipControls.index(\.gazeY)
    private static let yaw = PipControls.index(\.yaw), nod = PipControls.index(\.nod), tilt = PipControls.index(\.tilt)

    // MARK: - Springs

    private struct Spring {
        let stiffness, damping: Float
        /// A spring trails its goal; reading the curve this far ahead makes a pose land when its beat says.
        let lead: TimeInterval
        init(_ rate: Float, _ settle: Float, early: TimeInterval = 0) {
            stiffness = rate * rate
            damping = 2 * settle * rate
            lead = Double(2 * settle / rate) * 0.85 + early
        }
    }

    /// Eyes are quickest and start first, then the face, the head, the body, the paws, and the tail last.
    private static let springs: [Spring] = {
        var all = [Spring](repeating: Spring(30, 0.85), count: PipControls.count)
        func set(_ spring: Spring, _ paths: PartialKeyPath<PipControls>...) { for path in paths { all[PipControls.index(path)] = spring } }
        set(Spring(17, 0.62), \.x, \.z)
        set(Spring(20, 0.50), \.y)
        set(Spring(17, 0.66), \.pitch, \.roll, \.turn)
        set(Spring(18, 0.58), \.bend, \.side, \.twist)
        set(Spring(24, 0.32), \.stretch)
        set(Spring(19, 0.66, early: 0.03), \.yaw, \.nod)
        set(Spring(17, 0.55), \.tilt)
        set(Spring(24, 0.45), \.earLeft, \.earRight)
        set(Spring(12, 0.55), \.tailYaw, \.tailLift, \.tailCurl, \.tailRoll)
        set(Spring(19, 0.60), \.armLeft, \.armRight, \.foreLeft, \.foreRight)
        set(Spring(21, 0.66), \.reachLeft, \.reachRight)
        set(Spring(18, 0.38), \.pawLeft, \.pawRight)
        set(Spring(20, 0.80), \.gripLeft, \.gripRight, \.fours, \.seated, \.curled)
        set(Spring(22, 0.75), \.footLeftX, \.footLeftY, \.footLeftZ, \.footRightX, \.footRightY, \.footRightZ, \.toeLeft, \.toeRight)
        set(Spring(52, 0.95, early: 0.07), \.gazeX, \.gazeY)
        set(Spring(42, 0.95, early: 0.02), \.lidLeft, \.lidRight, \.smileLeft, \.smileRight)
        set(Spring(28, 0.50, early: 0.03), \.browLeft, \.browRight, \.worry, \.wide)
        set(Spring(30, 0.62), \.mouthOpen, \.mood, \.round)
        set(Spring(9, 1), \.blush, \.wag)
        set(Spring(26, 0.62), \.liftLeft, \.liftRight)
        return all
    }()

    // MARK: - Curve

    /// Every control through its beats: eases in and out of holds and turns, flows straight through in-betweens, and
    /// never overshoots by itself (monotone cubic); overshoot belongs to the springs.
    private struct Curve {
        private var times: [TimeInterval], poses: [PipControls], slopes: [PipControls]
        private var loops = false

        init(still pose: PipControls) { (times, poses, slopes) = ([0], [pose], [.zero]) }

        init(from start: PipControls, beats: [PipGesture.Beat], loops: Bool) {
            self.loops = loops
            let beats = beats.filter { $0.at > 0 }
            times = [0] + beats.map(\.at)
            poses = [start] + beats.map(\.pose)
            slopes = [PipControls](repeating: .zero, count: times.count)
            for i in times.indices.dropFirst() {
                let end = i == times.count - 1
                if end && !loops { continue }
                let next = end ? 2 : i + 1 // a loop's last beat is its first again
                guard next < times.count else { continue }
                let a = Float(times[i] - times[i - 1]), b = Float(times[next] - times[next - 1])
                for c in 0..<PipControls.count {
                    let into = (poses[i][c] - poses[i - 1][c]) / a, out = (poses[next][c] - poses[next - 1][c]) / b
                    if into * out > 0 { slopes[i][c] = 3 * (a + b) / ((2 * b + a) / into + (b + 2 * a) / out) }
                }
            }
            if loops, times.count > 2 { slopes[1] = slopes[times.count - 1] }
        }

        mutating func shift(by turns: Float) { for i in poses.indices { poses[i].turn += turns; poses[i].yaw += turns } }

        /// A loop repeats from its first beat; the way in from the pose before it plays once.
        func wrap(_ time: TimeInterval) -> TimeInterval {
            guard loops, times.count > 2, let end = times.last, time > end else { return time }
            return times[1] + (time - times[1]).truncatingRemainder(dividingBy: end - times[1])
        }

        func sample(_ time: TimeInterval) -> PipControls {
            var pose = PipControls.zero
            for c in 0..<PipControls.count { pose[c] = sample(time, channel: c) }
            return pose
        }

        func sample(_ time: TimeInterval, channel c: Int) -> Float {
            let time = wrap(time)
            guard let next = times.firstIndex(where: { $0 > time }) else { return poses[poses.count - 1][c] }
            guard next > 0 else { return poses[0][c] }
            let i = next - 1, h = Float(times[next] - times[i]), s = Float(time - times[i]) / h, s2 = s * s, s3 = s2 * s
            return (2 * s3 - 3 * s2 + 1) * poses[i][c] + (s3 - 2 * s2 + s) * h * slopes[i][c] + (3 * s2 - 2 * s3) * poses[next][c] + (s3 - s2) * h * slopes[next][c]
        }
    }
}

// MARK: - Controls as a list

extension PipControls {
    /// Every control is a `Float`, so the springs can walk them by index.
    static let count = MemoryLayout<PipControls>.size / MemoryLayout<Float>.size
    static let zero: PipControls = {
        var pose = PipControls()
        for i in 0..<count { pose[i] = 0 }
        return pose
    }()

    static func index(_ path: PartialKeyPath<PipControls>) -> Int { MemoryLayout<PipControls>.offset(of: path)! / MemoryLayout<Float>.size }

    subscript(i: Int) -> Float {
        get { withUnsafeBytes(of: self) { $0.load(fromByteOffset: i * MemoryLayout<Float>.size, as: Float.self) } }
        set { withUnsafeMutableBytes(of: &self) { $0.storeBytes(of: newValue, toByteOffset: i * MemoryLayout<Float>.size, as: Float.self) } }
    }

    /// This pose on a stance: whatever the pose leaves alone comes from the stance, and the body moves from where the
    /// stance has it. A paw the pose uses lets go; a sitting Pip lifts one paw where he is and gets up for two.
    func resolved(on stance: PipControls) -> PipControls {
        guard !whole else { return self }
        let rest = PipControls(), usesLeft = armLeft != rest.armLeft, usesRight = armRight != rest.armRight
        let base = stance.seated > 0 && usesLeft && usesRight ? rest : stance
        var pose = self
        for i in 0..<Self.count where pose[i] == rest[i] { pose[i] = base[i] }
        for path in [\.x, \.y, \.z, \.pitch, \.bend, \.turn, \.footLeftX, \.footLeftZ, \.footRightX, \.footRightZ, \.tailYaw, \.tailLift, \.tailCurl, \.tailRoll] as [WritableKeyPath<PipControls, Float>] {
            pose[keyPath: path] = self[keyPath: path] - rest[keyPath: path] + base[keyPath: path]
        }
        if base.seated > 0 { pose.y = max(pose.y, base.y - 0.05) } // his hips are on the floor already
        if usesLeft { pose.gripLeft = 0 }
        if usesRight { pose.gripRight = 0; pose.card = 0 }
        return pose
    }
}
