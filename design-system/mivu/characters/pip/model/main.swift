import CoreGraphics
import Foundation
import ImageIO
import Metal
import UniformTypeIdentifiers

// Runs the app's own Pip on the Mac. `build.sh` compiles it together with the files in ios/Mivu/Design.
enum PipIdleScheduler { enum Beat { case blink, doubleBlink, glance, earFlick, weightShift, yawn, stretch, hugTail, curlUp } }

let args = Array(CommandLine.arguments.dropFirst()), app = args[0]
let device = MTLCreateSystemDefaultDevice()!
let shaders = try String(contentsOfFile: app + "/Design/PipShaders.metal", encoding: .utf8)
let pip = try PipRenderer(device: device, library: device.makeLibrary(source: shaders, options: nil),
                          mesh: Data(contentsOf: URL(fileURLWithPath: app + "/Resources/Characters/pip/pip.mesh")))

func save(_ image: CGImage, _ path: String) {
    let file = CGImageDestinationCreateWithURL(URL(fileURLWithPath: path) as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(file, image, nil)
    precondition(CGImageDestinationFinalize(file), path)
}

switch args[1] {
case "bones": // where the bones are in each pose his other bodies are sculpted in, for model.py
    for (name, pose) in [("stand", PipControls.standing), ("sit", .sitting), ("sleep", .asleep)] {
        var bones = pip.skeleton
        bones.pose(pose) { _, _, turn in turn }
        let rows = bones.matrices(stretch: 0).map { m in (0..<4).flatMap { r in (0..<4).map { "\(m[$0][r])" } }.joined(separator: " ") }
        try "\(pose.turn) \(pose.x) \(pose.z)\n\(rows.joined(separator: "\n"))\n".write(toFile: name + ".txt", atomically: true, encoding: .utf8)
    }
case "stills": // the app's still pictures: the resting frame itself, so nothing moves when the live Pip takes over
    let frames: [(String, PipMotion.Stance, CGRect)] = [
        ("PipResting", .sitting, CGRect(x: -2.39, y: -0.24, width: 4.05, height: 4.6)),
        ("PipPreview", .sitting, CGRect(x: -2.62, y: -0.35, width: 4.5, height: 4.5)),
        ("PipProgress", .presenting, CGRect(x: -2.30, y: -0.24, width: 4.93, height: 5.6)),
        ("PipCoach", .peeking, CGRect(x: -2.05, y: 1.39, width: 3.95, height: 4.1)),
    ]
    for (name, stance, frame) in frames {
        let side = max(frame.width, frame.height), square = CGRect(x: frame.midX - side / 2, y: frame.midY - side / 2, width: side, height: side)
        for dark in [false, true] {
            save(pip.image(of: PipMotion(skeleton: pip.skeleton, stance: stance), frame: square, height: 600, dark: dark)!,
                 "\(app)/Assets.xcassets/Companion/Pip/\(name).imageset/pip\(dark ? "-dark" : "").png")
        }
    }
default: // <out.png> <gesture>...: twelve moments of each, one row a gesture
    let names = args.dropFirst(2), side = 300, sheet = CGContext(data: nil, width: side * 12, height: side * names.count, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    for (row, name) in names.enumerated() {
        let gesture = PipGestureLibrary.named(name)
        var motion = PipMotion(skeleton: pip.skeleton, stance: name.hasPrefix("progress") || name.hasPrefix("presenting") ? .presenting : .sitting)
        motion.play(gesture)
        for column in 0..<12 {
            for _ in 0..<Int((gesture.duration + 0.5) * 5) { motion.advance(1 / 60) }
            sheet.draw(pip.image(of: motion, frame: CGRect(x: -3, y: -0.5, width: 6, height: 6), height: side, dark: false)!,
                       in: CGRect(x: column * side, y: (names.count - 1 - row) * side, width: side, height: side))
        }
    }
    save(sheet.makeImage()!, args[1])
}
