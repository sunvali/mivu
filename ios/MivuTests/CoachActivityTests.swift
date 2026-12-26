import Foundation
import Testing
@testable import Mivu

private actor ActivityInference {
    private var continuation: CheckedContinuation<CoachInferenceResult, Never>?
    var started = false

    func respond() async -> CoachInferenceResult {
        await withCheckedContinuation {
            continuation = $0
            started = true
        }
    }

    func finish() {
        continuation?.resume(returning: CoachInferenceResult(model: "fixture", text: "Synthetic guidance", calls: [], outputItems: []))
        continuation = nil
    }
}

@Suite @MainActor struct CoachActivityTests {
    @Test func thinkingTracksTheActualInferenceAndClearsOnCancellation() async throws {
        let path = URL.temporaryDirectory.appending(path: "CoachActivity-" + UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: path) }
        let store = DiaryStore(directory: path)
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic coach"))
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        let suspended = ActivityInference()
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in await suspended.respond() } })
        coach.draft.text = "Synthetic question"
        #expect(await coach.send())

        let deadline = ContinuousClock().now.advanced(by: .seconds(10))
        while !(await suspended.started) && ContinuousClock().now < deadline {
            try await Task.sleep(for: .milliseconds(10))
        }
        guard await suspended.started else {
            coach.cancel(); await suspended.finish(); await coach.waitForWorker()
            Issue.record("Inference did not start")
            return
        }

        #expect(coach.activity == .thinking)
        #expect(coach.activityTurnID == coach.captureReceipt)
        #expect(coach.captureReceipt != nil)
        coach.cancel()
        #expect(coach.activity == nil)
        await suspended.finish()
        await coach.waitForWorker()
        #expect(coach.activity == nil)
    }

    /// "Ask Pip to fix this" opens an older message, so its own reply used to arrive off screen.
    @Test func sendingFromAnOlderMessageShowsTheNewOne() async throws {
        let path = URL.temporaryDirectory.appending(path: "CoachActivity-" + UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: path) }
        let store = DiaryStore(directory: path)
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic coach"))
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in
            CoachInferenceResult(model: "fixture", text: "Synthetic guidance", calls: [], outputItems: [])
        } })
        coach.draft.text = "Synthetic first"
        #expect(await coach.send())
        await coach.waitForWorker()
        await coach.loadTimelineIfNeeded()
        let timeline = try #require(coach.timeline)
        await timeline.loadLatest()
        let older = try #require(timeline.exchanges.first?.id)
        await timeline.seek(.turn(older))
        guard case .history = timeline.window.viewport else { Issue.record("The seek did not hold the older message"); return }
        coach.draft.text = "Synthetic second"
        #expect(await coach.send())
        #expect(timeline.window.viewport == .latest)
        #expect(timeline.exchanges.last?.id == coach.captureReceipt)
        coach.cancel(); await coach.waitForWorker()
    }
}
