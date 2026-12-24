import Foundation
import Testing
import UIKit
@testable import Mivu

@Suite(.serialized) @MainActor struct CompanionAssetTests {
    private var pip: CharacterDescriptor { CharacterCatalog.bundled.resolve("pip") }
    private var second: CharacterDescriptor {
        CharacterDescriptor(id: "test-second", displayName: "Test Second",
                            fallbackAssetPrefix: "Second",
                            previewAssetName: "TestPreview")
    }

    private func output(_ pose: CompanionPose = .resting, reaction: UUID? = nil,
                        playback: MotionPolicy.Playback = .animated) -> CompanionOutput {
        CompanionOutput(pose: pose, playback: playback, reactionID: reaction, nextDeadline: nil)
    }

    private func ready() async throws -> CompanionRuntime {
        let runtime = CompanionRuntime()
        await runtime.select(pip)
        await runtime.attach(eligible: true)
        #expect(runtime.isReady)
        return runtime
    }

    private func mount(_ player: PipRigView) throws -> UIWindow {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 160, height: 160)
        let controller = UIViewController()
        let view = UIView()
        CompanionRigHost.install(player, in: view)
        view.frame = CGRect(x: 0, y: 0, width: 160, height: 160)
        window.rootViewController = controller
        controller.view.addSubview(view)
        window.isHidden = false
        controller.view.layoutIfNeeded()
        return window
    }

    @Test func allPosesAndRepeatedReactCanBeApplied() async throws {
        let runtime = try await ready()
        for pose in CompanionPose.allCases {
            let reaction = ![.resting, .attentive, .thinking, .recovery].contains(pose) ? UUID() : nil
            await runtime.apply(output(pose, reaction: reaction), darkMode: true)
            #expect(runtime.displayedPose == pose)
        }
        let before = runtime.triggerCount
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        #expect(runtime.triggerCount == before + 2)
    }

    @Test func withoutARendererTheStillPictureStays() async throws {
        let runtime = CompanionRuntime(renderer: nil, load: { nil })
        await runtime.select(pip)
        await runtime.attach(eligible: true)
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        #expect(!runtime.isReady && runtime.isPaused && !runtime.isIdleScheduled)
        #expect(runtime.fallbackAssetName(for: .today) == "PipResting" && runtime.fallbackAssetName(for: .coach) == "PipCoach"
                && runtime.fallbackAssetName(for: .progress) == "PipProgress")
        await runtime.select(second)
        #expect(runtime.fallbackAssetName(for: .coach) == "SecondCoach")
    }

    /// Switching tabs must never flash the still picture: a new surface has the live Pip in its first frame.
    @Test func onceLoadedANewSurfaceStartsWithTheLivePip() async throws {
        _ = try #require(await PipRenderer.load())
        let progress = CompanionRuntime(surface: .progress)
        #expect(progress.isReady && progress.rig?.motion.stance == .presenting)
        let rig = progress.rig
        await progress.select(pip)
        await progress.attach(eligible: true)
        #expect(progress.rig === rig && rig?.motion.stance == .presenting)
    }

    @Test func hiddenOutputPausesAndCancelsReaction() async throws {
        let runtime = try await ready()
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        await runtime.apply(output(.thinking, playback: .hidden), darkMode: false)
        #expect(runtime.isPaused)
        #expect(runtime.displayedPose == .resting)
        await runtime.apply(output(.thinking, playback: .hidden), darkMode: false)
        #expect(runtime.rig?.isLive == false && !runtime.isIdleScheduled)
    }

    @Test func rapidLoadCancellationCannotAttachStalePlayer() async throws {
        let gate = SuspendedAssetLoad()
        let runtime = CompanionRuntime(renderer: nil, load: { await gate.load() })
        await runtime.select(pip)
        let old = Task { await runtime.attach(eligible: true) }
        try await gate.waitForCalls(1)
        await runtime.attach(eligible: false)
        let latest = Task { await runtime.attach(eligible: true) }
        try await gate.waitForCalls(2)
        gate.complete(1)
        await latest.value
        let rig = try #require(runtime.rig)
        gate.complete(0)
        await old.value
        #expect(runtime.rig === rig)
        #expect(runtime.isReady && !runtime.isPaused)
    }

    @Test func switchReleasesOldPlayerAndDropsLateLoad() async throws {
        let gate = SuspendedAssetLoad()
        let runtime = CompanionRuntime(renderer: nil, load: { await gate.load() })
        await runtime.select(pip)
        let old = Task { await runtime.attach(eligible: true) }
        try await gate.waitForCalls(1)
        await runtime.select(second)
        #expect(runtime.rig == nil && !runtime.isReady)
        let latest = Task { await runtime.attach(eligible: true) }
        try await gate.waitForCalls(2)
        gate.complete(1)
        await latest.value
        let rig = try #require(runtime.rig)
        gate.complete(0)
        await old.value
        #expect(runtime.character.id == second.id && runtime.rig === rig)
    }

    @Test func switchClearsOldReactionAndStartsNewResting() async throws {
        let runtime = try await ready()
        await runtime.apply(output(.reviewed, reaction: UUID()), darkMode: false)
        weak let oldRig = runtime.rig
        await runtime.select(second)
        #expect(runtime.rig == nil && runtime.isPaused)
        #expect(oldRig == nil)
        await runtime.attach(eligible: true)
        #expect(runtime.triggerCount == 0)
        #expect(runtime.displayedPose == .resting)
    }

    @Test func hiddenLoadCompletionCannotAttachOrPlay() async throws {
        let gate = SuspendedAssetLoad()
        let runtime = CompanionRuntime(renderer: nil, load: { await gate.load() })
        await runtime.select(pip)
        let pending = Task { await runtime.attach(eligible: true) }
        try await gate.waitForCalls(1)
        await runtime.attach(eligible: false)
        gate.complete(0)
        await pending.value
        #expect(runtime.rig == nil && !runtime.isReady && runtime.isPaused)
    }

    @Test func actualRepeatedGesturesAdvanceAndSettleWithoutHostTimer() async throws {
        let runtime = try await ready()
        let rig = try #require(runtime.rig)
        let window = try mount(rig)
        defer { runtime.stop(); window.isHidden = true }
        let hour = Calendar.current.component(.hour, from: Date())
        let moments: [(CompanionPose, PipMoment)] = [(.submitted, .submitted), (.saved, .saved), (.saved, .saved),
                                                     (.reviewed, .reviewed), (.greeting, .greeting(hour: hour))]
        for (pose, moment) in moments {
            let duration = PipGestureLibrary.gesture(for: moment).duration
            let began = ContinuousClock.now
            await runtime.apply(output(pose, reaction: UUID()), darkMode: false)
            #expect(runtime.displayedPose == pose)
            #expect(rig.isLive && rig.motion.isPlaying)
            while runtime.displayedPose != .resting, began.duration(to: .now) < .seconds(duration + 10) {
                try await Task.sleep(for: .milliseconds(10))
            }
            #expect(runtime.displayedPose == .resting)
            #expect(began.duration(to: .now) >= .seconds(duration - 0.04))
            #expect(rig.isLive, "Completed gestures settle into gentle breathing")
        }
        #expect(runtime.triggerCount == 5)
    }

    @Test func ordinaryPoseUpdatesDoNotCreateReactions() async throws {
        let runtime = try await ready()
        for _ in 0..<5 {
            await runtime.apply(output(), darkMode: false)
            await runtime.apply(output(.attentive), darkMode: false)
            await runtime.apply(output(.thinking), darkMode: false)
            await runtime.apply(output(.recovery), darkMode: false)
        }
        #expect(runtime.triggerCount == 0)
        let blink = output(reaction: UUID())
        await runtime.apply(blink, darkMode: false)
        await runtime.apply(blink, darkMode: false)
        #expect(runtime.triggerCount == 1)
    }

    @Test func reattachmentDoesNotReplayStaleActionTrigger() async throws {
        let runtime = try await ready()
        let action = output(.saved, reaction: UUID())
        await runtime.apply(action, darkMode: false)
        await runtime.attach(eligible: false)
        await runtime.attach(eligible: true)
        await runtime.apply(action, darkMode: false)
        #expect(runtime.triggerCount == 1)
        #expect(runtime.displayedPose == .resting)
        let rig = try #require(runtime.rig)
        let window = try mount(rig)
        defer { runtime.stop(); window.isHidden = true }
        try await Task.sleep(for: .milliseconds(80))
        #expect(rig.isLive, "Reattachment resumes breathing without replaying the consumed reaction")
        #expect(runtime.displayedPose == .resting)
    }

    @Test func appearanceChangeDoesNotRetriggerActiveAction() async throws {
        let runtime = try await ready()
        let action = output(.reviewed, reaction: UUID())
        await runtime.apply(action, darkMode: false)
        await runtime.apply(action, darkMode: true)
        #expect(runtime.triggerCount == 1)
        #expect(runtime.displayedPose == .reviewed)
    }

    @Test func obsoleteViewTeardownPreservesReplacementAndFreshGesture() async throws {
        let runtime = try await ready()
        let rig = try #require(runtime.rig)
        let oldWindow = try mount(rig)
        let oldContainer = try #require(rig.superview)
        let newWindow = try mount(rig)
        let newContainer = try #require(rig.superview)
        #expect(oldContainer !== newContainer)
        defer { runtime.stop(); oldWindow.isHidden = true; newWindow.isHidden = true }
        CompanionRigHost.dismantleUIView(oldContainer, coordinator: rig)
        #expect(rig.superview === newContainer)
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        try await Task.sleep(for: .milliseconds(50))
        #expect(rig.isLive && rig.motion.isPlaying)
        #expect(rig.superview === newContainer)
    }

    /// Folding the Duo builds a new container while the old one still gets updates; Progress then showed an empty space.
    @Test(arguments: [true, false]) func outgoingContainerNeverLeavesTheNewOneEmpty(newIsOnScreen: Bool) throws {
        let renderer = try #require(PipRenderer.shared), rig = PipRigView(renderer: renderer)
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.isHidden = false
        defer { window.isHidden = true }
        let old = CompanionRigHost.Container(rig: rig), new = CompanionRigHost.Container(rig: rig)
        if newIsOnScreen { window.addSubview(new) }
        CompanionRigHost.update(rig, in: old)
        CompanionRigHost.dismantleUIView(old, coordinator: rig)
        if !newIsOnScreen { window.addSubview(new) }
        #expect(rig.superview === new && rig.window != nil)
    }

    @Test func containerThatNeverReachesTheScreenLeavesHimWhereHeIs() throws {
        let renderer = try #require(PipRenderer.shared), rig = PipRigView(renderer: renderer)
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.isHidden = false
        defer { window.isHidden = true }
        let shown = CompanionRigHost.Container(rig: rig)
        window.addSubview(shown)
        let dropped = CompanionRigHost.Container(rig: rig)
        CompanionRigHost.dismantleUIView(dropped, coordinator: rig)
        #expect(rig.superview === shown)
    }

    @Test func interruptionBeforeFirstFrameDropsTheCanceledReaction() async throws {
        let runtime = try await ready()
        await runtime.apply(output(.saved, reaction: UUID()), darkMode: false)
        await runtime.apply(output(.attentive), darkMode: false)
        let rig = try #require(runtime.rig)
        let window = try mount(rig)
        defer { runtime.stop(); window.isHidden = true }
        try await Task.sleep(for: .milliseconds(500))
        #expect(runtime.displayedPose == .attentive)
        await runtime.reconcileMount(rig)
        #expect(rig.isLive, "Quiet typing keeps gentle breathing instead of freezing")
    }

    @Test func allFallbacksHaveBothAppearanceVariantsWithIdenticalBounds() throws {
        let runtime = CompanionRuntime()
        var size: CGSize?
        for surface in [CompanionSurface.today, .coach, .progress] {
            for style in [UIUserInterfaceStyle.light, .dark] {
                let image = try #require(UIImage(named: runtime.fallbackAssetName(for: surface), in: .main,
                                               compatibleWith: UITraitCollection(userInterfaceStyle: style)))
                if let size { #expect(image.size == size) } else { size = image.size }
                #expect(image.size.width == image.size.height)
            }
        }
        #expect(UIImage(named: "PipPreview") != nil)
    }
}

@MainActor private final class SuspendedAssetLoad {
    private var continuations: [CheckedContinuation<Void, Never>] = []
    func load() async -> PipRenderer? {
        await withCheckedContinuation { continuations.append($0) }
        return await PipRenderer.load()
    }
    func waitForCalls(_ count: Int) async throws {
        let deadline = ContinuousClock.now.advanced(by: .seconds(2))
        while continuations.count < count, ContinuousClock.now < deadline { await Task.yield() }
        try #require(continuations.count >= count)
    }
    func complete(_ index: Int) { continuations[index].resume() }
}
