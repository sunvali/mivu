import Foundation
import simd

/// Everything Pip can do with his body and face, as plain numbers, so any pose flows into any other. Lengths are model
/// units (he stands 5.3 tall with his ears), angles are degrees. Left and right are the viewer's.
struct PipControls: Equatable {
    /// Which body he wears: 0 for all three is the upright one. Each was sculpted in the resting pose it is named after.
    var fours: Float = 0, seated: Float = 0, curled: Float = 0
    /// A pose complete in itself (all fours, sitting, asleep), not a change from the stance he is on.
    var whole: Bool { fours + seated + curled > 0 }

    // Weight: where the hips are, how the torso leans, and how squashed or stretched he is.
    var x: Float = 0, y: Float = 0, z: Float = 0
    /// Turns the whole body towards the viewer's right. `pitch` tips it forward, `roll` to the right.
    var turn: Float = 16, pitch: Float = 0, roll: Float = 0
    var bend: Float = 0, side: Float = 0, twist: Float = 0, stretch: Float = 0
    // The head is aimed in the room, not on the neck: the body can move under a steady look.
    var yaw: Float = 2, nod: Float = 0, tilt: Float = 0
    /// Ears stand up and forward with +, fold down and back with -.
    var earLeft: Float = 0, earRight: Float = 0
    /// The tail curls upwards; `tailRoll` turns that curl to the side, to wrap it round him.
    var tailYaw: Float = 78, tailLift: Float = 8, tailCurl: Float = 24, tailRoll: Float = 0
    /// An arm hangs at 0, points out at 90 and up at 170; `fore` swings it from the side to the front. `reach` 1 is straight.
    /// `paw` bends the wrist, `open` spreads the toes and shows the pads.
    var armLeft: Float = 28, foreLeft: Float = 10, reachLeft: Float = 0.94, pawLeft: Float = 0, openLeft: Float = 0
    var armRight: Float = 28, foreRight: Float = 10, reachRight: Float = 0.94, pawRight: Float = 0, openRight: Float = 0
    /// Holds a paw at a spot on the floor (or on Coach's ledge, with `restY`) while the body moves above it.
    var gripLeft: Float = 0, gripRight: Float = 0, restX: Float = 0, restY: Float = 0, restZ: Float = 0.62, restGap: Float = 0.30
    /// How high a gripping paw is off its spot: a step, a tap, a paw held up to listen.
    var liftLeft: Float = 0, liftRight: Float = 0
    // Feet stay where they are put; `toe` lifts the heel.
    var footLeftX: Float = -0.52, footLeftY: Float = 0, footLeftZ: Float = 0, toeLeft: Float = 0
    var footRightX: Float = 0.52, footRightY: Float = 0, footRightZ: Float = 0, toeRight: Float = 0
    // Eyes: `lid` closes from above, `smile` pushes up from below until the eye is a happy arc.
    var lidLeft: Float = 0.05, lidRight: Float = 0.05, smileLeft: Float = 0, smileRight: Float = 0
    var wide: Float = 0, gazeX: Float = 0, gazeY: Float = 0
    /// Brows go up with +; `worry` lifts their inner ends.
    var browLeft: Float = 0, browRight: Float = 0, worry: Float = 0
    /// `mood` lifts the mouth's corners, `round` pulls it into an "o".
    var mouthOpen: Float = 0, mood: Float = 1, round: Float = 0, blush: Float = 0, adore: Float = 0
    /// Progress: reading glasses, and the chart card in the right paw.
    var glasses: Float = 0, card: Float = 0
    /// 0 to 1: the tail wags hard enough to take the hips along; the whole body shakes with laughter.
    var wag: Float = 0, laugh: Float = 0
    /// Worked out by `PipMotion`, never authored: how high a hop has him, and his breath.
    var air: Float = 0, breath: Float = 0
}

/// The skeleton of `pip.mesh`. The order is the file's.
enum PipJoint: Int, CaseIterable {
    case hips, spine, chest, neck, head, jaw
    case earLeft, earTipLeft, armLeft, foreLeft, pawLeft, toesLeft, legLeft, shinLeft, footLeft
    case earRight, earTipRight, armRight, foreRight, pawRight, toesRight, legRight, shinRight, footRight
    case tail0, tail1, tail2, tail3, tail4, tail5, knot, scarfA, scarfB, glasses, card
}

/// Turns `PipControls` into where every bone is. Feet and gripping paws are pinned and the limbs bend to meet them.
struct PipSkeleton {
    struct Bone {
        var turn = simd_quatf(ix: 0, iy: 0, iz: 0, r: 1), at = SIMD3<Float>(), scale = SIMD3<Float>(1, 1, 1)
    }
    let parents: [Int], rest: [SIMD3<Float>]
    private(set) var bones: [Bone]

    init(parents: [Int], rest: [SIMD3<Float>]) {
        self.parents = parents
        self.rest = rest
        bones = rest.map { Bone(at: $0) }
    }

    subscript(joint: PipJoint) -> Bone {
        get { bones[joint.rawValue] }
        set { bones[joint.rawValue] = newValue }
    }
    private func offset(_ joint: PipJoint) -> SIMD3<Float> { rest[joint.rawValue] - rest[parents[joint.rawValue]] }

    /// Places `joint` on its parent, turned by `turn` in the room.
    private mutating func hang(_ joint: PipJoint, _ turn: simd_quatf, shift: SIMD3<Float> = .zero) {
        let parent = bones[parents[joint.rawValue]]
        self[joint] = Bone(turn: turn, at: parent.at + parent.turn.act(offset(joint) * parent.scale + shift))
    }

    mutating func pose(_ c: PipControls, loose: (PipJoint, Bone, simd_quatf) -> simd_quatf) {
        let stage = spin(c.turn, .up)
        // Hips to head.
        let hips = stage * spin(c.roll, .away) * spin(c.pitch, .right)
        self[.hips] = Bone(turn: hips, at: SIMD3(c.x, rest[0].y + c.y + c.air, c.z))
        let give = spin(c.side / 2, .away) * spin(c.bend / 2, .right) * spin(c.twist / 2, .up)
        hang(.spine, hips * give)
        hang(.chest, self[.spine].turn * give)
        self[.chest].scale = SIMD3(1 + 0.035 * c.breath, 1 + 0.01 * c.breath, 1 + 0.05 * c.breath)
        let head = spin(c.yaw, .up) * spin(c.nod, .right) * spin(c.tilt, .away)
        hang(.neck, simd_slerp(self[.chest].turn, head, 0.5))
        hang(.head, head, shift: SIMD3(0, -0.15 + 0.012 * c.breath, 0.05))
        hang(.jaw, head * spin(8 * c.mouthOpen, .right))
        hang(.glasses, head)
        self[.glasses].scale = SIMD3(repeating: min(max(c.glasses, 0), 1.1))
        // Ears.
        for (ear, tip, side, perk) in [(PipJoint.earLeft, PipJoint.earTipLeft, Float(-1), c.earLeft), (.earRight, .earTipRight, 1, c.earRight)] {
            let fold = max(0, -perk)
            // Ears keep showing the viewer their open side, the way they are always drawn, however far the head turns.
            hang(ear, head * spin(-20 * sin(c.yaw.radians), SIMD3(side * 0.56, 0.83, 0)) * spin(side * (fold * 1.0 - max(0, perk) * 0.5), .away) * spin(-fold * 0.75 + max(0, perk) * 0.4, .right))
            settle(ear, loose)
            hang(tip, self[ear].turn * spin(side * fold * 0.35, .away))
            settle(tip, loose)
        }
        // Scarf.
        hang(.knot, self[.neck].turn)
        for leaf in [PipJoint.scarfA, .scarfB] { hang(leaf, self[.knot].turn); settle(leaf, loose) }
        // The tail starts from where the hips point but keeps its own lift, so tipping forward does not fling it up.
        let level = stage * spin(c.pitch * 0.25, .right)
        hang(.tail0, level * spin(c.tailYaw, .up) * spin(c.tailLift, .right) * spin(c.tailRoll, .away))
        for (i, joint) in [PipJoint.tail1, .tail2, .tail3, .tail4, .tail5].enumerated() {
            hang(joint, bones[parents[joint.rawValue]].turn * spin(c.tailCurl * [0.5, 0.8, 1, 1.3, 1.5][i], .right))
            settle(joint, loose)
        }
        // Legs reach for the floor.
        for (leg, shin, foot, x, y, z, toe) in [(PipJoint.legLeft, PipJoint.shinLeft, PipJoint.footLeft, c.footLeftX, c.footLeftY, c.footLeftZ, c.toeLeft),
                                               (.legRight, .shinRight, .footRight, c.footRightX, c.footRightY, c.footRightZ, c.toeRight)] {
            let ankle = stage.act(SIMD3(x, 0, z)) + SIMD3(0, rest[foot.rawValue].y + y + c.air, 0) + stage.act(SIMD3(0, sin(toe.radians) * 0.24, (1 - cos(toe.radians)) * 0.24))
            let out = stage * spin(x * 44, .up)
            // Sitting down spreads the knees.
            let knee = out * spin((x < 0 ? -1 : 1) * 80 * min(max(-c.y - 0.3, 0), 0.6), .up)
            reach(leg, shin, to: ankle, knee: knee.act(SIMD3(0, 0.15, 1)), front: out.act(SIMD3(0, 0, 1)), most: 1.12)
            self[foot] = Bone(turn: out * spin(toe, .right), at: self[shin].at + self[shin].turn.act(offset(foot) * self[shin].scale))
        }
        // Arms: a free one is aimed from the shoulder, a gripping one is pinned to the floor or the ledge.
        let chest = self[.chest].turn
        for (arm, fore, paw, toes, side, raise, forward, length, wrist, open, grip, lift) in
            [(PipJoint.armLeft, PipJoint.foreLeft, PipJoint.pawLeft, PipJoint.toesLeft, Float(-1), c.armLeft, c.foreLeft, c.reachLeft, c.pawLeft, c.openLeft, c.gripLeft, c.liftLeft),
             (.armRight, .foreRight, .pawRight, .toesRight, 1, c.armRight, c.foreRight, c.reachRight, c.pawRight, c.openRight, c.gripRight, c.liftRight)] {
            let grip = min(max(grip, 0), 1)
            hang(arm, chest)
            let shoulder = self[arm].at, full: Float = 1.12
            let a = raise.radians, f = forward.radians
            let aim = chest.act(SIMD3(side * sin(a) * cos(f), -cos(a), sin(a) * sin(f) + 0.05))
            let free = shoulder + aim * full * length
            let spot = stage.act(SIMD3(c.restX + side * c.restGap, 0, c.restZ + 0.25 * lift)) + SIMD3(0, 0.23 + c.restY + c.air + lift, 0)
            let up = min(max((raise - 40) / 60, 0), 1)
            let elbow = simd_mix(chest.act(SIMD3(side * 0.9, -0.5 - up * 0.6, -0.9 + up * 0.7)), stage.act(SIMD3(side * 0.25, 0, -1)), SIMD3(repeating: grip))
            // Palms face the body when an arm hangs, and the viewer when a paw opens.
            let palm = simd_normalize(simd_mix(simd_mix(chest.act(SIMD3(-side * 0.8, 0, -0.6)), SIMD3(0.05, 0, 1), SIMD3(repeating: min(max(open, 0), 1))), stage.act(SIMD3(0, -1, -0.35)), SIMD3(repeating: grip)))
            reach(arm, fore, to: simd_mix(free, spot, SIMD3(repeating: grip)), knee: elbow, front: palm, most: 1.35 + 0.2 * grip)
            // On all fours the arms are front legs, and as sturdy.
            for joint in [arm, fore] { self[joint].scale *= SIMD3(1, 1 + 0.2 * grip, 1 + 0.2 * grip) }
            let along = self[fore].turn.act(simd_normalize(offset(paw)))
            let bent = simd_quatf(angle: -side * wrist.radians, axis: SIMD3(0, 0, 1)).act(along)
            let flat = stage.act(SIMD3(side * 0.05, -0.16 - 3 * lift, 1))
            let turn = aimed(simd_normalize(offset(paw)), simd_normalize(simd_mix(bent, flat, SIMD3(repeating: grip))), front: palm)
            self[paw] = Bone(turn: turn, at: self[fore].at + self[fore].turn.act(offset(paw) * self[fore].scale.y))
            let spread = min(max(open, 0), 1), curl = (1 - spread) * (1 - grip) * 16
            self[paw].scale = SIMD3(repeating: 1 - 0.3 * grip) // a hand is bigger than a foot
            hang(toes, turn * simd_quatf(angle: curl.radians * side, axis: simd_normalize(simd_cross(offset(paw), SIMD3(0, 0, -1)) * side)))
            if side > 0 { // the card faces the viewer whatever the wrist does, so it tucks away while his back is turned
                let facing = min(max((stage.act(SIMD3(0, 0, 1)).z + 0.1) / 0.5, 0), 1)
                self[.card] = Bone(turn: spin(-14, .up) * spin(6, .away), at: self[paw].at + SIMD3(0.12, 0.42, 0.22), scale: SIMD3(repeating: min(max(c.card, 0), 1.1) * facing))
            }
            // Closed, the toes tuck into a round little paw.
            self[toes].scale = self[paw].scale * simd_mix(SIMD3(0.62, 0.46, 1.45), SIMD3(repeating: 1.04), SIMD3(repeating: spread))
        }
    }

    private mutating func settle(_ joint: PipJoint, _ loose: (PipJoint, Bone, simd_quatf) -> simd_quatf) {
        self[joint].turn = loose(joint, self[joint], self[joint].turn)
    }

    /// Two bones to a point: bends towards `knee`, and stretches a little past straight up to `most`.
    private mutating func reach(_ upper: PipJoint, _ lower: PipJoint, to goal: SIMD3<Float>, knee: SIMD3<Float>, front: SIMD3<Float>, most: Float) {
        let parent = bones[parents[upper.rawValue]], from = parent.at + parent.turn.act(offset(upper))
        let end = lower.rawValue + 1 // the joint after the lower bone
        let first = offset(lower), second = rest[end] - rest[lower.rawValue]
        var a = simd_length(first), b = simd_length(second)
        let line = goal - from, distance = max(simd_length(line), 0.05), straight = (a + b) * 0.999
        let longer = min(max(distance / straight, 1), most)
        a *= longer; b *= longer
        let d = min(max(distance, abs(a - b) + 0.02), (a + b) * 0.999), way = line / distance
        let along = (a * a + d * d - b * b) / (2 * d), out = max(0, a * a - along * along).squareRoot()
        var pole = knee - way * simd_dot(knee, way)
        pole = simd_length(pole) > 0.001 ? simd_normalize(pole) : SIMD3(0, 0, 1)
        let joint = from + way * along + pole * out, tip = from + way * d
        self[upper] = Bone(turn: aimed(simd_normalize(first), simd_normalize(joint - from), front: front), at: from, scale: SIMD3(repeating: longer))
        self[lower] = Bone(turn: aimed(simd_normalize(second), simd_normalize(tip - joint), front: front), at: joint, scale: SIMD3(repeating: longer))
    }

    /// What each vertex is moved by, squashed or stretched from the floor up.
    func matrices(stretch: Float) -> [simd_float4x4] {
        let tall = 1 + stretch, thin = 1 / tall.squareRoot()
        let middle = self[.hips].at
        let squash = simd_float4x4(rows: [SIMD4(thin, 0, 0, middle.x * (1 - thin)), SIMD4(0, tall, 0, 0), SIMD4(0, 0, thin, middle.z * (1 - thin)), SIMD4(0, 0, 0, 1)])
        return zip(bones, rest).map { bone, rest in
            var m = simd_float4x4(bone.turn)
            m.columns.0 *= bone.scale.x; m.columns.1 *= bone.scale.y; m.columns.2 *= bone.scale.z
            m.columns.3 = SIMD4(bone.at - simd_make_float3(m * SIMD4(rest, 0)), 1)
            return squash * m
        }
    }
}

extension SIMD3<Float> {
    static let up = SIMD3<Float>(0, 1, 0), right = SIMD3<Float>(1, 0, 0), away = SIMD3<Float>(0, 0, -1)
}
extension Float { var radians: Float { self * .pi / 180 } }
func spin(_ degrees: Float, _ axis: SIMD3<Float>) -> simd_quatf { simd_quatf(angle: degrees.radians, axis: axis) }
/// The turn that takes the bone direction `from` to `to` and the model's front as near as it gets to `front`.
func aimed(_ from: SIMD3<Float>, _ to: SIMD3<Float>, front: SIMD3<Float>) -> simd_quatf {
    func frame(_ y: SIMD3<Float>, _ hint: SIMD3<Float>) -> simd_float3x3 {
        var x = simd_cross(y, hint)
        x = simd_length(x) > 0.001 ? simd_normalize(x) : simd_normalize(simd_cross(y, SIMD3(0.1, 1, 0.2)))
        return simd_float3x3(x, y, simd_cross(x, y))
    }
    return simd_quatf(frame(to, front) * frame(from, SIMD3(0, 0, 1)).transpose)
}
