import Metal
import Testing
import UIKit
import simd
@testable import Mivu

@Suite(.serialized) @MainActor struct PipRigViewTests {
    private func renderer() async throws -> PipRenderer { try #require(await PipRenderer.load()) }

    @Test func aDamagedMeshIsRefused() async throws {
        let good = try await renderer(), library = try #require(good.device.makeDefaultLibrary())
        let url = try #require(Bundle.main.url(forResource: "pip", withExtension: "mesh", subdirectory: "Characters/pip"))
        let mesh = try Data(contentsOf: url)
        #expect(mesh.count < 3_000_000)
        for bad in [Data(), Data([1, 2, 3]), mesh.dropLast(2) as Data, Data(repeating: 0xFF, count: 64)] {
            #expect(throws: PipRenderer.Failure.self) { try PipRenderer(device: good.device, library: library, mesh: bad) }
        }
    }

    /// A mesh the shaders cannot read draws nothing, and nothing else would notice.
    @Test(arguments: [PipMotion.Stance.sitting, .peeking, .presenting])
    func heIsDrawnInBothAppearances(stance: PipMotion.Stance) async throws {
        let renderer = try await renderer(), motion = PipMotion(skeleton: renderer.skeleton, stance: stance)
        let pictures = try [false, true].map { dark in
            try #require(renderer.image(of: motion, frame: PipRigView.frame(for: stance), height: 200, dark: dark)?.dataProvider?.data as Data?)
        }
        for pixels in pictures {
            let drawn = stride(from: 3, to: pixels.count, by: 4).count { pixels[$0] > 200 }
            #expect(Double(drawn) / Double(pixels.count / 4) > 0.25)
        }
        // Only his shadow on the ground differs, and Coach cuts him off above it.
        #expect((pictures[0] != pictures[1]) == (stance != .peeking))
    }

    /// Every gesture, on every surface: smooth, finite, and back where it began.
    @Test(arguments: [PipMotion.Stance.sitting, .peeking, .presenting])
    nonisolated func gesturesNeverJumpAndSettle(stance: PipMotion.Stance) async throws {
        let skeleton = try #require(await PipRenderer.load()).skeleton
        for gesture in PipGestureLibrary.all {
            await Task.yield() // the app tests beside this one need the threads too
            var pip = PipMotion(skeleton: skeleton, stance: stance), idle = pip
            pip.play(gesture)
            var last = pip.skeleton[.head].at, jump: Float = 0
            for _ in 0..<Int((gesture.duration + 2.5) * 60) {
                pip.advance(1 / 60)
                idle.advance(1 / 60)
                jump = max(jump, simd_distance(pip.skeleton[.head].at, last))
                last = pip.skeleton[.head].at
            }
            #expect((0..<PipControls.count).allSatisfy { pip.controls[$0].isFinite }, "\(gesture.name)")
            #expect(jump < 0.45, "\(gesture.name) jumps \(jump) in one frame")
            #expect(pip.isAsleep == gesture.sleeps)
            if !gesture.loops && !gesture.sleeps {
                #expect(simd_distance(last, idle.skeleton[.head].at) < 0.06, "\(gesture.name) does not come back to rest")
            }
        }
    }

    @Test func playCompletionReportsInterruption() async throws {
        let rig = PipRigView(renderer: try await renderer())
        var results: [Bool] = []
        rig.play(PipGestureLibrary.named("saved")) { results.append($0) }
        rig.play(PipGesture("short") { $0.settle(at: 0.1) }) { results.append($0) }
        #expect(results == [false], "the new gesture ends the old one at once")
        for _ in 0..<200 where results.count < 2 { try await Task.sleep(for: .milliseconds(10)) }
        #expect(results == [false, true] && rig.isLive, "he goes on breathing after it")
        rig.play(PipGestureLibrary.named("thinking")) { results.append($0) }
        rig.stop()
        #expect(results == [false, true, false] && !rig.isLive)
    }

    @Test func aRunningRigIsReleased() async throws {
        weak var gone: PipRigView?
        do {
            let rig = PipRigView(renderer: try await renderer())
            rig.play(PipGestureLibrary.named("thinking")) { _ in }
            gone = rig
        }
        for _ in 0..<100 where gone != nil { try await Task.sleep(for: .milliseconds(10)) }
        #expect(gone == nil, "the display link must not keep him alive")
    }
}
