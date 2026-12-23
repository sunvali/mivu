import Foundation
import Observation
import UIKit

@MainActor @Observable final class CompanionRuntime {
    private(set) var isPaused = true
    private(set) var character = CharacterCatalog.bundled.resolve("pip")
    private var renderer: PipRenderer?
    @ObservationIgnored private var builtRig: PipRigView?
    /// Built on first use: SwiftUI makes and drops a runtime each time it re-creates the view that owns one.
    var rig: PipRigView? {
        guard let renderer else { return nil }
        if let builtRig { return builtRig }
        let rig = PipRigView(renderer: renderer)
        rig.rest(on: latestSurface.stance)
        builtRig = rig
        return rig
    }
    var isReady: Bool { renderer != nil }
    private(set) var displayedPose: CompanionPose = .resting
    private(set) var triggerCount = 0
    /// Counts `stop()` calls, so a view that still shows him knows to start him again.
    private(set) var stopCount = 0
    /// Observable by tests: the last gesture handed to the rig, the idle beats started, and where the eyes point.
    @ObservationIgnored private(set) var lastGestureName: String?
    @ObservationIgnored private(set) var idleBeatCount = 0
    @ObservationIgnored private(set) var gestureStarts = 0
    @ObservationIgnored private(set) var playedGestures: [String] = []
    @ObservationIgnored private(set) var gaze = CGPoint.zero
    @ObservationIgnored var isIdleScheduled: Bool { idleTask != nil }
    @ObservationIgnored private var latestSurface: CompanionSurface = .today
    @ObservationIgnored private var displayedSurface: CompanionSurface = .today
    @ObservationIgnored private var idleTask: Task<Void, Never>?
    @ObservationIgnored private var playbackGeneration = 0
    @ObservationIgnored private var gestureToken = 0
    @ObservationIgnored private var gestureActive = false
    /// He woke up to play a one-shot. Its timer has run out by the time he is awake, so settling back to rest must not cancel it.
    @ObservationIgnored private var wakingToReact = false
    @ObservationIgnored private var live = false
    @ObservationIgnored private var eligible = false
    @ObservationIgnored private var selected = false
    @ObservationIgnored private var latestDark = false
    @ObservationIgnored private var consumedReaction: UUID?
    @ObservationIgnored private var latestOutput: CompanionOutput?
    @ObservationIgnored private var scheduler: PipIdleScheduler
    @ObservationIgnored private var lastInput: Date
    @ObservationIgnored private let clock: () -> Date
    @ObservationIgnored private let sleep: (TimeInterval) async throws -> Void
    @ObservationIgnored private let load: @MainActor () async -> PipRenderer?

    private static let restGesture = PipGesture("rest") { $0.settle(at: 0.3) }
    private var isAsleep: Bool { rig?.motion.isAsleep == true }

    init(surface: CompanionSurface = .today, renderer: PipRenderer? = PipRenderer.ready,
         load: @escaping @MainActor () async -> PipRenderer? = PipRenderer.load, clock: @escaping () -> Date = Date.init,
         sleep: @escaping (TimeInterval) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
         random: any RandomNumberGenerator = SystemRandomNumberGenerator()) {
        self.clock = clock
        self.sleep = sleep
        self.load = load
        scheduler = PipIdleScheduler(random: random)
        lastInput = clock()
        self.renderer = renderer
        (latestSurface, displayedSurface) = (surface, surface)
    }

    func select(_ character: CharacterDescriptor) async {
        guard !selected || self.character.id != character.id else { return }
        stop()
        if self.character.id != character.id { (builtRig, renderer) = (nil, nil) }
        self.character = character
        selected = true
        latestOutput = nil
        consumedReaction = nil
        displayedPose = .resting
        triggerCount = 0
    }

    func attach(eligible: Bool) async {
        guard self.eligible != eligible else { return }
        self.eligible = eligible
        if eligible, let reaction = latestOutput?.reactionID { consumedReaction = reaction }
        if renderer == nil, eligible {
            let loaded = await load()
            guard self.eligible else { return }
            if renderer == nil, let loaded {
                renderer = loaded
                show(latestSurface)
            }
            isPaused = false
            return // nothing to reset, and a reaction that came in while he loaded still has to play
        }
        pauseAndReset()
        isPaused = !eligible
    }

    func apply(_ output: CompanionOutput, darkMode: Bool, surface: CompanionSurface = .today) async {
        latestOutput = output
        latestSurface = surface
        latestDark = darkMode
        guard eligible, output.playback == .animated else {
            if let reaction = output.reactionID { consumedReaction = reaction }
            pauseAndReset()
            if eligible, output.playback == .staticPose { showStill(output) }
            return
        }
        guard let rig else { isPaused = true; return }
        rig.isDark = darkMode
        let freshReaction = output.reactionID != nil && output.reactionID != consumedReaction
        let oneShot = Self.isOneShot(output.pose)
        let pose = oneShot && !freshReaction && (displayedPose != output.pose || !gestureActive) ? .resting : output.pose
        let surfaceChanged = surface != displayedSurface
        if pose != .attentive { gaze = .zero }
        let typingGaze = pose == .attentive ? Self.typingGaze(output.typingProgress) : nil
        let changed = pose != displayedPose || surfaceChanged
        isPaused = false
        if surfaceChanged { show(surface) }
        startIdle()
        if !(changed || freshReaction || !live), let typingGaze, typingGaze != gaze {
            gaze = typingGaze // same pose: only the eyes follow the text, never a restart
            rig.look(at: typingGaze)
        } else if changed || freshReaction || !live {
            playbackGeneration += 1
            let token = playbackGeneration
            live = true
            displayedPose = pose
            displayedSurface = surface
            if freshReaction && (oneShot || pose == .resting) { triggerCount += 1 }
            if pose != .resting || freshReaction { lastInput = clock() }
            if let moment = Self.moment(for: pose, tapLevel: output.tapLevel, hour: Calendar.current.component(.hour, from: clock())) {
                if let typingGaze { gaze = typingGaze }
                play(PipGestureLibrary.gesture(for: moment)) { [weak self] _ in
                    guard let self, token == self.playbackGeneration else { return }
                    if oneShot { self.displayedPose = .resting }
                }
            } else if isAsleep || wakingToReact {
                // A quiet re-render does not wake a sleeping Pip, or stop one who woke to react.
            } else {
                if freshReaction { rig.blink() }
                play(Self.restGesture) { _ in }
            }
        }
        if let reaction = output.reactionID { consumedReaction = reaction }
    }

    func reconcileMount(_ mounted: PipRigView) async {
        guard rig === mounted, eligible, let latestOutput else { return }
        await apply(latestOutput, darkMode: latestDark, surface: latestSurface)
    }

    /// The small acknowledgement for a touch that cannot start a reaction. Never interrupts anything.
    func earTwitch() {
        guard eligible, live, !gestureActive, displayedPose == .resting, !isAsleep else { return }
        play(PipGestureLibrary.gesture(for: .earTwitch)) { _ in }
    }

    func stop() {
        stopCount += 1
        eligible = false
        pauseAndReset()
    }

    func fallbackAssetName(for surface: CompanionSurface = .today) -> String {
        character.fallbackAssetPrefix + (surface == .coach ? "Coach" : surface == .progress ? "Progress" : "Resting")
    }

    /// The one place app output becomes a moment. Resting has no moment.
    static func moment(for pose: CompanionPose, tapLevel: Int, hour: Int) -> PipMoment? {
        switch pose {
        case .resting: nil
        case .attentive: .attentive
        case .thinking: .thinking
        case .saved: .saved
        case .reviewed: .reviewed
        case .recovery: .recovery
        case .greeting: .greeting(hour: hour)
        case .submitted: .submitted
        case .firstMealToday: .firstMealToday
        case .dayComplete: .dayComplete
        case .curious: .curious
        case .tapped: .tapped(level: tapLevel)
        case .patted: .patted
        case .welcomeBack: .welcomeBack
        case .presentingCheer: .presenting(cheer: true)
        case .presentingCalm: .presenting(cheer: false)
        case .progressEntrance: .progressEntrance(cheer: false)
        case .progressEntranceCheer: .progressEntrance(cheer: true)
        case .progressRange: .progressRange
        case .progressTap: .progressTap(level: tapLevel)
        }
    }

    private static func isOneShot(_ pose: CompanionPose) -> Bool {
        ![.resting, .attentive, .thinking, .recovery, .presentingCheer, .presentingCalm].contains(pose)
    }

    /// Looks down at the field below Pip's paws and follows the caret left to right as the draft grows.
    private static func typingGaze(_ progress: Double) -> CGPoint {
        CGPoint(x: -0.3 + 1.3 * min(max(progress, 0), 1), y: 0.8)
    }

    /// Reduce Motion and friends: the rig holds the semantic pose with no animation and no timers.
    private func showStill(_ output: CompanionOutput) {
        guard let rig else { return }
        rig.isDark = latestDark
        let hour = Calendar.current.component(.hour, from: clock())
        var pose = Self.moment(for: output.pose, tapLevel: output.tapLevel, hour: hour).map(PipGestureLibrary.stillPose(for:)) ?? PipControls()
        if output.pose == .attentive {
            let point = Self.typingGaze(output.typingProgress)
            pose.gaze(Float(point.x), -Float(point.y))
        }
        rig.hold(pose)
    }

    private func show(_ surface: CompanionSurface) {
        scheduler.reset()
        displayedSurface = surface
        rig?.rest(on: surface.stance)
    }

    /// Plays `gesture`; `done(finished)` reports false when anything else takes the rig. A sleeping Pip wakes first.
    private func play(_ gesture: PipGesture, done: @escaping (Bool) -> Void) {
        guard let rig else { done(false); return }
        gestureToken += 1
        let token = gestureToken
        gestureActive = true
        gestureStarts += 1
        lastGestureName = gesture.name
        let wake = isAsleep && gesture.wakes ? PipGestureLibrary.named("wake") : nil
        wakingToReact = wake != nil && !gesture.loops
        let finish: (Bool) -> Void = { [weak self] finished in
            if let self, token == self.gestureToken { (self.gestureActive, self.wakingToReact) = (false, false) } // an interrupted gesture must not leave the idle loop waiting
            done(finished)
        }
        let perform = { [weak self, weak rig] in
            self?.record(gesture)
            rig?.play(gesture, completion: finish)
            if let self, self.gaze != .zero { rig?.look(at: self.gaze) } // typing: eyes on the text, not on the gesture's own mark
        }
        guard let wake else { perform(); return }
        record(wake)
        rig.play(wake) { [weak self] finished in
            guard finished, let self, token == self.gestureToken else { finish(false); return }
            perform()
        }
    }

    /// A test probe of what he really played; never grows for the session.
    private func record(_ gesture: PipGesture) { playedGestures = Array((playedGestures + [gesture.name]).suffix(8)) }

    private func startIdle() {
        guard idleTask == nil else { return }
        idleTask = Task { @MainActor [weak self] in await self?.idleLoop() }
    }

    private func idleLoop() async {
        while !Task.isCancelled {
            // Wait out feedback and gestures first, so the scheduler's hug-then-curl memory never advances unseen.
            guard live, displayedPose == .resting, !gestureActive else {
                do { try await sleep(0.5) } catch { return }
                continue
            }
            let now = clock()
            let surface = displayedSurface
            let next = scheduler.next(after: lastInput, now: now, surface: surface)
            do { try await sleep(max(0, next.at.timeIntervalSince(now))) } catch { return }
            // The wait can outlast a touch, a reaction or a surface change; a beat chosen before them is stale.
            guard !Task.isCancelled, let rig, live, displayedPose == .resting, !gestureActive,
                  lastInput <= now, displayedSurface == surface else {
                // The scheduler already counted a stale hug or curl as played; Pip never did it.
                if next.beat == .hugTail || next.beat == .curlUp { scheduler.reset() }
                continue
            }
            idleBeatCount += 1
            switch next.beat {
            case .blink: rig.blink()
            case .doubleBlink: rig.blink(double: true)
            case .glance(let point):
                rig.look(at: point)
                do { try await sleep(0.9) } catch { return }
                if live, !gestureActive, displayedPose == .resting { rig.look(at: nil) }
            default:
                guard let gesture = PipGestureLibrary.gesture(forIdle: next.beat, asleep: isAsleep) else { continue }
                await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
                    play(gesture) { _ in done.resume() }
                }
            }
        }
    }

    private func pauseAndReset() {
        playbackGeneration += 1
        gestureToken += 1
        gestureActive = false
        wakingToReact = false
        live = false
        isPaused = true
        idleTask?.cancel()
        idleTask = nil
        rig?.stop()
        gaze = .zero
        show(latestSurface)
        displayedPose = .resting
        if let reaction = latestOutput?.reactionID { consumedReaction = reaction }
    }
}
