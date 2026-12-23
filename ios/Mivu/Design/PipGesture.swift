import Foundation

/// App moments Pip reacts to. `PipGestureLibrary.gesture(for:)` is the only place that maps them to gestures.
enum PipMoment: Hashable {
    case greeting(hour: Int), welcomeBack, attentive, submitted, thinking, saved, reviewed, recovery
    case firstMealToday, dayComplete, curious, tapped(level: Int), patted, earTwitch
    /// Progress: leaning in over the chart; `cheer` on a good period, a calm smile otherwise.
    case presenting(cheer: Bool)
    /// Progress one-shots: opening the tab (`cheer` on an on-track period), switching range, and taps on Pip (`level` picks the next silly one).
    case progressEntrance(cheer: Bool), progressRange, progressTap(level: Int)
}

/// A little performance: the storytelling poses and when Pip hits them. `PipMotion` supplies everything between and after
/// them, so a gesture needs its anticipation, its action and its reaction, never ears, tail tips or scarf.
struct PipGesture {
    struct Beat {
        var at: TimeInterval
        var pose = PipControls()
        /// Jumps this high at the beat; the pose before it should crouch.
        var hop: Float = 0
        /// Whole turns on the spot on the way to this beat, + towards the viewer's right.
        var spin: Float = 0
        var hearts = 0
        var blinks = false
    }

    let name: String
    /// A one-shot ends on the resting pose; a loop's last beat is its first again.
    private(set) var beats: [Beat] = []
    var loops = false
    /// Falls asleep at the end, and whether playing it wakes a sleeper.
    var sleeps = false, wakes = true
    var duration: TimeInterval { beats.last?.at ?? 0 }

    /// `PipGesture("nod") { $0.at(0.2) { $0.pitch = 0.4 }; $0.settle(at: 0.6) }`
    init(_ name: String, loops: Bool = false, sleeps: Bool = false, wakes: Bool = true, _ build: (inout Builder) -> Void) {
        var builder = Builder()
        build(&builder)
        self.name = name
        self.loops = loops
        self.sleeps = sleeps
        self.wakes = wakes
        beats = builder.beats
        if loops { beats[beats.count - 1].pose = beats[0].pose }
    }

    struct Builder {
        fileprivate(set) var beats: [Beat] = []
        /// The full pose Pip hits at `time`, built from rest; whatever it leaves alone rests.
        mutating func at(_ time: TimeInterval, hop: Float = 0, spin: Float = 0, hearts: Int = 0, blinks: Bool = false, _ pose: (inout PipControls) -> Void = { _ in }) {
            var beat = Beat(at: time, hop: hop, spin: spin, hearts: hearts, blinks: blinks)
            pose(&beat.pose)
            beats.append(beat)
        }
        mutating func settle(at time: TimeInterval) { at(time) }
    }
}

/// The vocabulary gestures are written in. Each is a whole gesture of the body, so poses read like stage directions.
extension PipControls {
    enum Side { case left, right, both }

    /// `angle` lifts the arm from his side (0) past straight out (90); `fore` brings it round to the front, past 90 across him.
    mutating func arm(_ side: Side, _ angle: Float, fore: Float = 20, reach: Float = 0.95, open: Float = 0, paw: Float = 0) {
        if side != .right { (armLeft, foreLeft, reachLeft, openLeft, pawLeft) = (angle, fore, reach, open, paw) }
        if side != .left { (armRight, foreRight, reachRight, openRight, pawRight) = (angle, fore, reach, open, paw) }
    }
    mutating func ears(_ perk: Float) { (earLeft, earRight) = (perk, perk) }
    mutating func smile(_ amount: Float) { (smileLeft, smileRight) = (amount, amount) }
    mutating func lids(_ amount: Float) { (lidLeft, lidRight) = (amount, amount) }
    mutating func brows(_ up: Float) { (browLeft, browRight) = (up, up) }
    mutating func gaze(_ x: Float, _ y: Float) { (gazeX, gazeY) = (x, y) }
    /// Body and head turn together, the head a little less.
    mutating func face(_ angle: Float) { (turn, yaw) = (angle, angle * 0.8) }
    /// Knees bend and the body gives, the wind-up before anything that goes up.
    mutating func crouch(_ amount: Float) {
        y = -0.30 * amount
        stretch = -0.07 * amount
        bend += 8 * amount
        nod += 9 * amount
        ears(-12 * amount)
    }
    /// Up on his toes, long and proud.
    mutating func tall(_ amount: Float) {
        y = 0.06 * amount
        stretch = 0.07 * amount
        nod -= 6 * amount
        ears(9 * amount)
        (toeLeft, toeRight) = (28 * amount, 28 * amount)
    }
    /// Feet apart, for a planted, happy stance.
    mutating func plant(_ amount: Float) { (footLeftX, footRightX) = (-0.52 - 0.16 * amount, 0.52 + 0.16 * amount) }

    // MARK: Stances

    /// The storyboard's four-legged fox, turned a little to the side, for bows and stretches.
    static let standing: PipControls = {
        var pose = PipControls()
        (pose.gripLeft, pose.gripRight, pose.restZ, pose.restGap, pose.fours) = (1, 1, 0.70, 0.40, 1)
        (pose.turn, pose.pitch, pose.bend, pose.x, pose.y, pose.z) = (44, 38, -14, -0.11, -0.20, -0.11)
        (pose.footLeftX, pose.footLeftZ, pose.footRightX, pose.footRightZ) = (-0.36, -0.66, 0.36, -0.28)
        (pose.yaw, pose.nod, pose.tilt) = (10, 0, -3)
        (pose.tailYaw, pose.tailLift, pose.tailCurl) = (46, -13, 33)
        return pose
    }()

    /// His rest on Today: sitting up like a good fox, front paws together, looking at you.
    static let sitting: PipControls = {
        var pose = PipControls()
        (pose.seated, pose.gripLeft, pose.gripRight, pose.restZ) = (1, 1, 1, 0.62)
        pose.restGap = 0.15
        (pose.turn, pose.pitch, pose.bend, pose.x, pose.y, pose.z) = (14, 12, -4, -0.05, -0.80, -0.23)
        (pose.footLeftX, pose.footLeftZ, pose.footRightX, pose.footRightZ) = (-0.50, 0.35, 0.50, 0.35)
        (pose.yaw, pose.tilt, pose.tailYaw, pose.tailLift, pose.tailCurl) = (2, 6, 60, -4, 26)
        return pose
    }()

    /// Coach: leaning on the composer with both paws on its edge.
    static let peeking: PipControls = {
        var pose = PipControls()
        (pose.gripLeft, pose.gripRight, pose.restY, pose.restZ) = (1, 1, 1.42, 0.66)
        (pose.turn, pose.pitch, pose.bend, pose.y) = (4, 12, 4, -0.12)
        (pose.yaw, pose.tilt) = (2, -4)
        return pose
    }()

    /// Progress: reading glasses on, the chart card held up beside him.
    static let presenting: PipControls = {
        var pose = PipControls()
        pose.arm(.right, 72, fore: 30, reach: 0.86)
        (pose.card, pose.glasses) = (1, 1)
        (pose.turn, pose.yaw, pose.tilt) = (10, 4, 3)
        return pose
    }()

    /// Curled up with his chin on his paws and his tail round him.
    static let asleep: PipControls = {
        var pose = PipControls()
        (pose.curled, pose.gripLeft, pose.gripRight, pose.restZ) = (1, 1, 1, 1.06)
        pose.restGap = 0.20
        (pose.turn, pose.pitch, pose.bend, pose.y, pose.x, pose.z) = (-75, 84, 26, -0.76, 0.72, -0.34)
        (pose.footLeftX, pose.footLeftZ, pose.footRightX, pose.footRightZ) = (-0.40, -0.10, 0.40, -0.10)
        (pose.yaw, pose.nod, pose.tilt) = (-20, 4, -8)
        (pose.tailYaw, pose.tailLift, pose.tailCurl, pose.tailRoll) = (-78, 0, 34, 90)
        pose.lids(1)
        pose.ears(-10)
        (pose.mood, pose.worry) = (0.8, 0.05)
        return pose
    }()
}
