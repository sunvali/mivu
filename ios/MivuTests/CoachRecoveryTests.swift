import Foundation
import Testing
@testable import Mivu

private actor RecoveryCalls {
    private(set) var count = 0
    private(set) var delays: [Int64] = []
    func next() -> Int { count += 1; return count }
    func record(_ delay: Duration) { delays.append(delay.components.seconds) }
}

/// What the person sees when a reply fails for a reason that is not theirs to fix.
@Suite @MainActor struct CoachRecoveryTests {
    @Test func successfulSnapClearsPreviousWorkerErrorAcrossPasses() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let day = try await diary.store.startDay(expectedProfileID: owner)
        try await diary.refresh(profileID: owner)
        let calls = RecoveryCalls()
        let arguments = #"{"target_local_date":"\#(day.localDate)","items":[{"name":"Synthetic toast","quantity":1,"unit":"serving","kcal":140,"carbs":20,"protein":6,"fat":4}]}"#
        let food = CoachToolCall(id: "snap", callID: "snap", name: "log_food", namespace: "mivu", arguments: arguments)
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in
            switch await calls.next() {
            case 1: throw ResponsesClient.Failure.invalidInput
            case 2: return CoachInferenceResult(model: "fixture", text: "", calls: [food], outputItems: [])
            default: return CoachInferenceResult(model: "fixture", text: "Fixture finished.", calls: [], outputItems: [])
            }
        } })
        coach.draft.text = "Synthetic question"
        #expect(await coach.send()); await coach.waitForWorker()
        try #require(coach.errorMessage != nil)
        var snap = MealDraft(); snap.photos = [SyntheticConnectionProbe.image]
        #expect(await diary.capture(snap, dayID: day.id))
        coach.resume(); await coach.waitForWorker()
        await coach.refreshActiveOperation()
        let saved = try await diary.store.snapshotForExport()
        #expect(saved.meals.count == 1 && saved.meals.first?.items.first?.name == "Synthetic toast")
        #expect(saved.coachTurns.filter { $0.state == .needsRetry }.count == 1)
        #expect(coach.companionTurn?.state == .completed)
        #expect(coach.errorMessage == nil && !coach.companionNeedsRecovery)
    }

    private func fixture() async throws -> (DiaryViewModel, URL) {
        let path = URL.temporaryDirectory.appending(path: "CoachRecovery-" + UUID().uuidString)
        let store = DiaryStore(directory: path)
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic coach"))
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        return (diary, path)
    }
    private func turn(_ diary: DiaryViewModel) async throws -> CoachTurn {
        try #require(try await diary.store.snapshotForExport().coachTurns.first)
    }
    private func coach(_ diary: DiaryViewModel, calls: RecoveryCalls, retryPause: Duration = .seconds(20),
                       reply: @escaping @Sendable (Int) async throws -> String) -> CoachViewModel {
        CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in
            CoachInferenceResult(model: "fixture", text: try await reply(await calls.next()), calls: [], outputItems: [])
        } }, sleep: { await calls.record($0) }, retryPause: retryPause)
    }

    /// An expired background lease calls enterBackground; coming back calls enterForeground.
    @Test func replyCutOffByLeavingTheAppFinishesOnReturn() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { call in
            if call == 1 { try await Task.sleep(for: .seconds(30)) }
            return "Synthetic guidance"
        }
        coach.draft.text = "Synthetic question"
        #expect(await coach.send())
        while await calls.count == 0 { try await Task.sleep(for: .milliseconds(10)) }
        coach.enterBackground()
        await coach.waitForWorker()
        let away = try await turn(diary)
        #expect(away.state == .captured && away.failureReason == nil, "A cut-off reply waits; it has not failed")
        coach.enterForeground()
        await coach.waitForWorker()
        #expect(try await turn(diary).assistantText == "Synthetic guidance")
        #expect(!coach.companionNeedsRecovery)
    }

    /// The resumed reply replays the receipt of food that already saved instead of logging it again.
    @Test func replyCutOffAfterTheFoodSavedDoesNotSaveItTwice() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let day = try await diary.store.startDay(expectedProfileID: owner)
        try await diary.refresh(profileID: owner)
        let calls = RecoveryCalls()
        let food = CoachInferenceResult(model: "fixture", text: "", calls: [CoachToolCall(id: "cut-off-food", callID: "cut-off-food", name: "log_food", namespace: "mivu",
            arguments: "{\"target_local_date\":\"\(day.localDate)\",\"items\":[{\"name\":\"Synthetic toast\",\"quantity\":1,\"unit\":\"serving\",\"kcal\":530,\"carbs\":1,\"protein\":2,\"fat\":3}]}")], outputItems: [])
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in
            let call = await calls.next()
            if call == 1 { return food }
            if call == 2 { try await Task.sleep(for: .seconds(30)) }
            return CoachInferenceResult(model: "fixture", text: "Fixture finished.", calls: [], outputItems: [])
        } })
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send())
        while await calls.count < 2 { try await Task.sleep(for: .milliseconds(10)) }
        coach.enterBackground()
        await coach.waitForWorker()
        let away = try await turn(diary)
        #expect(away.state == .captured && away.receipts.count == 1)
        coach.enterForeground()
        await coach.waitForWorker()
        let back = try await turn(diary)
        #expect(back.state == .completed && back.receipts.count == 1)
        #expect(try await diary.store.snapshotForExport().meals.count == 1)
    }

    @Test func serverErrorGetsLongerRetriesThenSaysBusyNotOffline() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { _ in throw ResponsesClient.Failure.http(status: 503) }
        coach.draft.text = "Synthetic question"
        #expect(await coach.send()); await coach.waitForWorker()
        #expect(await calls.delays == [1, 2, 4, 8, 15])
        #expect(try await turn(diary).state == .needsRetry, "The phone is online, so waiting for the network would never end")
        #expect(coach.errorMessage == String(localized: "ChatGPT is busy right now. Your message is saved; try again soon."))
    }

    @Test func oneFailedSignInRefreshIsRetriedNotShown() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { call in
            if call == 1 { throw SessionError.networkUnavailable }
            return "Synthetic guidance"
        }
        coach.draft.text = "Synthetic question"
        #expect(await coach.send()); await coach.waitForWorker()
        #expect(try await turn(diary).assistantText == "Synthetic guidance")
        #expect(coach.errorMessage == nil)
    }

    @Test func busyMeansTheServiceAnswered() {
        #expect(ProbeRunner.isBusy(ResponsesClient.Failure.usageUnavailable))
        #expect(ProbeRunner.isBusy(SessionError.providerFailure(503)))
        #expect(!ProbeRunner.isTransient(SessionError.providerFailure(400)))
        // No answer at all may be the connection, so these keep waiting for the network.
        #expect(!ProbeRunner.isBusy(URLError(.timedOut)) && ProbeRunner.isTransient(URLError(.timedOut)))
        #expect(!ProbeRunner.isBusy(SessionError.networkUnavailable) && ProbeRunner.isTransient(SessionError.networkUnavailable))
    }

    /// "sushi added" contains "i added", which once read as the reply claiming "I added".
    @Test func foodNameEndingInIIsNotASaveClaim() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let coach = coach(diary, calls: RecoveryCalls()) { _ in "Sushi added to rice is a common mix." }
        coach.draft.text = "Synthetic question"
        #expect(await coach.send()); await coach.waitForWorker()
        #expect(try await turn(diary).assistantText == "Sushi added to rice is a common mix.")
    }

    @Test func failedNewestMessageIsRetriedOnceWithoutATap() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls, retryPause: .milliseconds(1)) { call in
            if call == 1 { throw ResponsesClient.Failure.http(status: 400) }
            return "Synthetic guidance"
        }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        await coach.waitForAutoRetry()
        #expect(try await turn(diary).assistantText == "Synthetic guidance")
        #expect(coach.errorMessage == nil && !coach.companionNeedsRecovery)
    }

    @Test func messageThatKeepsFailingIsRetriedOnlyOnce() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls, retryPause: .milliseconds(1)) { _ in throw ResponsesClient.Failure.http(status: 400) }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        await coach.waitForAutoRetry()
        // Reopening the app does not spend another attempt either.
        coach.enterForeground(); await coach.waitForWorker()
        #expect(await calls.count == 2)
        #expect(try await turn(diary).state == .needsRetry, "Try again stays for the person")
    }

    @Test func oneTurnsOwnFailureDoesNotStrandTheNextQueuedTurn() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { call in
            if call == 1 { throw ResponsesClient.Failure.invalidInput }
            return "Synthetic guidance"
        }
        coach.enterBackground()
        _ = try await capturedTurn(diary.store, text: "Synthetic first", photos: [], expectedProfileID: owner)
        _ = try await capturedTurn(diary.store, text: "Synthetic second", photos: [], at: Date().addingTimeInterval(1), expectedProfileID: owner)
        coach.enterForeground(); await coach.waitForWorker()
        let states = try await diary.store.snapshotForExport().coachTurns.map(\.state)
        #expect(states.sorted { $0.rawValue < $1.rawValue } == [.completed, .needsRetry])
        #expect(coach.errorMessage == nil && !coach.companionNeedsRecovery)
    }

    @Test func networkFailureStillStopsTheQueue() {
        #expect(!CoachViewModel.isTurnScoped(URLError(.notConnectedToInternet)))
        #expect(!CoachViewModel.isTurnScoped(ResponsesClient.Failure.quotaReached))
        #expect(!CoachViewModel.isTurnScoped(ResponsesClient.Failure.unauthorized))
        #expect(!CoachViewModel.isTurnScoped(DiaryError.wrongOwner))
        #expect(CoachViewModel.isTurnScoped(DiaryError.staleRevision))
    }

    @Test func backgroundLeaseExpiringInsideBeginIsStillEnded() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let coach = coach(diary, calls: RecoveryCalls()) { _ in "Synthetic guidance" }
        coach.enterBackground()
        _ = try await capturedTurn(diary.store, text: "Synthetic pending", photos: [], expectedProfileID: owner)
        try await diary.refresh(profileID: owner)
        var ends = 0
        coach.continueInBackground(begin: { expire in expire(); return true }, end: { ends += 1 })
        #expect(ends == 1)
    }

    @Test func backgroundFinishesAPendingTurnWithoutANewCapture() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let coach = coach(diary, calls: RecoveryCalls()) { _ in "Synthetic guidance" }
        coach.enterBackground()
        _ = try await capturedTurn(diary.store, text: "Synthetic pending", photos: [], expectedProfileID: owner)
        try await diary.refresh(profileID: owner)
        #expect(coach.hasPendingWork)
        coach.continueInBackground(begin: { _ in true }, end: {})
        await coach.waitForBackgroundCompletion()
        #expect(try await turn(diary).assistantText == "Synthetic guidance")
    }

    @Test func usageLimitIsNotRetried() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls, retryPause: .milliseconds(1)) { _ in throw ResponsesClient.Failure.quotaReached }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        await coach.waitForAutoRetry()
        #expect(await calls.count == 1)
    }

    /// The person may have sent it again or logged it by hand, so only the newest message retries by itself.
    @Test func olderFailureWaitsForTryAgain() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { call in
            if call == 1 { throw ResponsesClient.Failure.http(status: 400) }
            return "Synthetic guidance"
        }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        coach.draft.text = "Synthetic toast again"
        #expect(await coach.send()); await coach.waitForWorker()
        let turns = try await diary.store.snapshotForExport().coachTurns
        #expect(await calls.count == 2)
        #expect(turns.map(\.state).sorted { $0.rawValue < $1.rawValue } == [.completed, .needsRetry])
    }

    /// Food logged by hand after the failure means the person did not wait; a retry could save it twice.
    @Test(arguments: [false, true]) func handLoggedFoodAfterTheFailureStopsTheRetry(dayRollsOver: Bool) async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let owner = try #require(diary.readModel?.profile.id)
        let day = try await diary.store.startDay(expectedProfileID: owner)
        try await diary.refresh(profileID: owner)
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { _ in throw ResponsesClient.Failure.http(status: 400) }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        let item = FoodItem(name: "Synthetic toast", quantity: 1, unit: "slice", nutrition: NutritionValues(kcal: 100), provenance: .user, reference: "Entered", uncertain: false)
        let payload = ManualNutritionPayload(profileID: owner, mealID: UUID(), submissionID: UUID(), operation: .create,
            target: .recorded(dayID: day.id, localDate: day.localDate, timeZoneID: day.timeZoneID), capturedAt: Date(), eatenAt: Date(), timePrecision: .exact, expectedMealRevision: nil, items: [item])
        _ = try await diary.store.saveManualNutrition(payload, expectedSelection: try #require(diary.selection), expectedProfileID: owner)
        if dayRollsOver { _ = try await diary.store.startDay(at: Date().addingTimeInterval(86_400), expectedProfileID: owner) }
        try await diary.refresh(profileID: owner)
        #expect(diary.readModel?.meals.isEmpty == dayRollsOver)
        coach.enterForeground(); await coach.waitForWorker()
        #expect(await calls.count == 1)
    }

    @Test func tryAgainThatFailsIsNotFollowedByAnUnaskedRetry() async throws {
        let (diary, path) = try await fixture(); defer { try? FileManager.default.removeItem(at: path) }
        let calls = RecoveryCalls()
        let coach = coach(diary, calls: calls) { _ in throw ResponsesClient.Failure.http(status: 400) }
        coach.draft.text = "Synthetic toast"
        #expect(await coach.send()); await coach.waitForWorker()
        await coach.retry(try await turn(diary).id); await coach.waitForWorker()
        coach.enterForeground(); await coach.waitForWorker()
        #expect(await calls.count == 2)
    }
}
