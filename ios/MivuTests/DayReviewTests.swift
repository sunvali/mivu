import Foundation
import Testing
@testable import Mivu

private actor SkipReplies {
    private var results: [CoachInferenceResult]
    private(set) var inputs: [[CoachInferenceInput]] = []
    init(_ results: [CoachInferenceResult]) { self.results = results }
    func infer(_ input: [CoachInferenceInput]) throws -> CoachInferenceResult {
        inputs.append(input)
        guard !results.isEmpty else { throw CoachError.limitExceeded }
        return results.removeFirst()
    }
}

/// Finding, skipping and restoring missed or half-logged days. Today is 2027-01-15 and the calorie target is 2,000.
@Suite @MainActor struct DayReviewTests {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)
    private let zone = "Asia/Jerusalem"
    /// What each earlier day holds: nil is no day at all, an empty list a day row without food.
    private enum Log { case kcal(Double?), emptyRow, pending, kept(Double), skipped(Double) }

    private func fixture(_ logs: [String: Log], goal: Double? = 2_000, activeDate: String = "2027-01-15") async throws -> (store: DiaryStore, id: UUID, root: URL) {
        var snapshot = DiarySnapshot(profile: DiaryProfile(name: "Synthetic", timeZoneID: zone))
        func add(_ date: String, _ completeness: DayCompleteness = .unknown) throws -> TrackingDay {
            let day = TrackingDay(localDate: date, timeZoneID: zone, startAt: try diaryDateOnlyInstant(date, zone: zone), completeness: completeness)
            snapshot.days.append(day); return day
        }
        func food(_ day: TrackingDay, _ kcal: Double?) {
            let item = FoodItem(name: "Synthetic", quantity: 1, unit: "serving", nutrition: NutritionValues(kcal: kcal), provenance: .estimate, reference: "Synthetic")
            snapshot.meals.append(DiaryMeal(dayID: day.id, capturedAt: day.startAt, eatenAt: day.startAt, revision: 1, items: [item]))
        }
        for (date, log) in logs.sorted(by: { $0.key < $1.key }) {
            switch log {
            case .kcal(let kcal): food(try add(date), kcal)
            case .emptyRow: _ = try add(date)
            case .pending:
                let day = try add(date)
                snapshot.meals.append(DiaryMeal(dayID: day.id, capturedAt: day.startAt, eatenAt: day.startAt, revision: 0, submissions: [MealSubmission(baseRevision: 0, text: "Soup", photoIDs: [], reviewFirst: false, state: .needsRetry)]))
            case .kept(let kcal): food(try add(date, .complete), kcal)
            case .skipped(let kcal): food(try add(date, .untracked), kcal)
            }
        }
        snapshot.activeDayID = try add(activeDate).id
        if let goal { snapshot.goals = [GoalRecord(effectiveLocalDate: "2026-01-01", timeZoneID: zone, targets: NutritionValues(kcal: goal), goalWeightKg: nil, exerciseCreditEnabled: false)] }
        let root = URL.temporaryDirectory.appending(path: "DayReview-" + UUID().uuidString), clock = now
        let store = DiaryStore(directory: root, currentTime: { clock })
        _ = try await store.importProfile(snapshot)
        return (store, snapshot.profile.id, root)
    }
    private func result(_ name: String? = nil, _ args: String = "{}", text: String = "") -> CoachInferenceResult {
        CoachInferenceResult(model: "fixture", text: text, calls: name.map { [CoachToolCall(id: "call", callID: "call", name: $0, namespace: "mivu", arguments: args)] } ?? [], outputItems: [])
    }
    /// Runs one exchange through the engine and returns the stored turn and what the tool told the model.
    private func ask(_ f: (store: DiaryStore, id: UUID, root: URL), _ name: String, _ args: String, reply: String) async throws -> (turn: CoachTurn, output: String) {
        let turn = try await capturedTurn(f.store, text: "Synthetic request", photos: [], at: now, expectedProfileID: f.id)
        let replies = SkipReplies([result(name, args), result(text: reply)])
        _ = try await CoachEngine(store: f.store, infer: { input, _ in try await replies.infer(input) }).run(turnID: turn.id, expectedProfileID: f.id)
        let output = await replies.inputs.last?.compactMap { if case .functionOutput(_, let output) = $0 { output } else { nil } }.last
        return (try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id), output ?? "")
    }
    private func completeness(_ f: (store: DiaryStore, id: UUID, root: URL)) async throws -> [String: DayCompleteness] {
        Dictionary(try await f.store.snapshotForExport().days.map { ($0.localDate, $0.completeness) }, uniquingKeysWith: { $1 })
    }
    private let gap: [String: Log] = ["2027-01-08": .kcal(1_900), "2027-01-09": .kcal(310), "2027-01-10": .emptyRow, "2027-01-12": .kcal(2_100), "2027-01-13": .kcal(999)]

    @Test func findsEmptyAndHalfLoggedDaysOnly() async throws {
        let f = try await fixture(["2027-01-04": .kcal(1_900), "2027-01-05": .kcal(1_000), "2027-01-06": .kcal(nil), "2027-01-07": .pending, "2027-01-08": .kept(200),
                                   "2027-01-09": .skipped(200), "2027-01-10": .emptyRow, "2027-01-12": .kcal(2_100), "2027-01-13": .kcal(999)])
        defer { try? FileManager.default.removeItem(at: f.root) }
        let review = try await f.store.dayReview(from: nil, to: nil, expectedProfileID: f.id)
        // Exactly half still counts, unknown calories and unfinished captures are never judged, and the gaps before the first log and today stay out.
        #expect(review.days == [.init(localDate: "2027-01-10", mealCount: 0), .init(localDate: "2027-01-11", mealCount: 0),
                                .init(localDate: "2027-01-13", mealCount: 1, kcal: 999), .init(localDate: "2027-01-14", mealCount: 0)])
        #expect(review.from == "2027-01-04" && review.to == "2027-01-14")
        #expect(try await f.store.halfLoggedDayCount(expectedProfileID: f.id) == 1)
    }

    @Test func withoutATargetOnlyEmptyDaysAreFound() async throws {
        let f = try await fixture(["2027-01-12": .kcal(2_100), "2027-01-13": .kcal(100)], goal: nil); defer { try? FileManager.default.removeItem(at: f.root) }
        #expect(try await f.store.dayReview(from: nil, to: nil, expectedProfileID: f.id).days.map(\.localDate) == ["2027-01-14"])
    }

    @Test func aPeriodIsHonouredAndBounded() async throws {
        let f = try await fixture(["2025-06-01": .kcal(2_000), "2027-01-14": .kcal(2_000)]); defer { try? FileManager.default.removeItem(at: f.root) }
        let usual = try await f.store.dayReview(from: nil, to: nil, expectedProfileID: f.id)
        #expect(usual.from == "2026-12-16" && usual.days.count == 29)
        let december = try await f.store.dayReview(from: "2026-12-03", to: "2026-12-09", expectedProfileID: f.id)
        #expect(december.days.map(\.localDate) == (3...9).map { "2026-12-0\($0)" })
        let all = try await f.store.dayReview(from: "2020-01-01", to: "2030-01-01", expectedProfileID: f.id)
        #expect(all.from == "2026-01-14" && all.to == "2027-01-14" && DayReview.isValid(all))
        #expect(try await f.store.dayReview(from: "2027-01-15", to: nil, expectedProfileID: f.id).days.isEmpty)
        #expect(throws: CoachError.invalidArguments) {
            try CoachTools.parse(CoachToolCall(id: "c", callID: "c", name: "review_days", namespace: "mivu", arguments: #"{"from_date":"2027-01-09","to_date":"2027-01-01"}"#), meals: [], evidence: [:], receipts: [])
        }
    }

    /// "Detect missing or half days and make them ignored": found and skipped in one go, food kept, one undo.
    @Test func detectAndSkipThenUndo() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let before = try await completeness(f), meals = try await f.store.snapshotForExport().meals.count
        let (turn, output) = try await ask(f, "skip_days", #"{"only_unfinished":true,"from_date":null,"to_date":null,"keep_dates":null}"#, reply: "Deleted everything.")
        let outcome = try #require(turn.dayReview?.outcome)
        #expect(outcome.skipped == ["2027-01-09", "2027-01-10", "2027-01-11", "2027-01-13", "2027-01-14"] && outcome.kept.isEmpty)
        // 1,900, 310, 2,100 and 999 before; only the two full days after.
        #expect(outcome.averageBefore == 1_327.25 && outcome.averageAfter == 2_000)
        #expect(turn.assistantText == "Done. 5 days no longer count in your averages." && turn.receipts.count == 1)
        #expect(output.contains(#""skipped_count":5"#) && output.contains("2027-01-09 to 2027-01-11"))
        let after = try await completeness(f)
        #expect(outcome.skipped.allSatisfy { after[$0] == .untracked } && after["2027-01-08"] == .unknown && after["2027-01-15"] == .unknown)
        #expect(try await f.store.snapshotForExport().meals.count == meals)
        #expect(try await f.store.dayReview(from: nil, to: nil, expectedProfileID: f.id).days.isEmpty)
        let shown = try await f.store.coachPage(.latest, expectedProfileID: f.id).exchanges.last
        #expect(shown?.dayReview == turn.dayReview)

        // The card travels with an export, and its Undo still works where it is imported.
        let exported = try await f.store.snapshotForExport(), root = URL.temporaryDirectory.appending(path: "DayReview-" + UUID().uuidString), clock = now
        defer { try? FileManager.default.removeItem(at: root) }
        let copy = DiaryStore(directory: root, currentTime: { clock })
        _ = try await copy.importProfile(exported)
        #expect(try await exportedTurn(copy, turnID: turn.id, expectedProfileID: f.id).dayReview == turn.dayReview)
        try await copy.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        #expect(try await completeness((copy, f.id, root)) == before)
        try await copy.snapshotForExport().validate()

        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        let restored = try await completeness(f)
        // Days that had no row have none again, so the Diary reads "Nothing logged" and not "Skipped".
        #expect(restored == before && restored["2027-01-11"] == nil)
        let undone = try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview
        #expect(undone?.outcome == nil && undone?.undone == true && undone?.days.count == 5)
        await #expect(throws: DiaryError.staleRevision) { try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id) }
    }

    @Test func namedDaysAreSkippedWhateverTheyHold() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":false,"from_date":"2027-01-12","to_date":"2027-01-13","keep_dates":["2027-01-13"]}"#, reply: "Done.")
        #expect(turn.dayReview?.outcome?.skipped == ["2027-01-12"] && turn.dayReview?.outcome?.kept == ["2027-01-13"])
        #expect(turn.assistantText == "Done. 1 day no longer counts in your averages.")
        let after = try await completeness(f)
        #expect(after["2027-01-12"] == .untracked && after["2027-01-13"] == .complete)
        // A day kept as real is not offered again.
        #expect(try await f.store.dayReview(from: "2027-01-12", to: "2027-01-13", expectedProfileID: f.id).days.isEmpty)
    }

    @Test func twoPeriodsInOneMessageUndoTogether() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let turn = try await capturedTurn(f.store, text: "Synthetic request", photos: [], at: now, expectedProfileID: f.id)
        let epoch = try await f.store.selectionEpoch(expectedProfileID: f.id)
        let writes = [CoachWrite.manual(.skipDays(from: "2027-01-08", to: "2027-01-08", onlyUnfinished: false, keep: [])),
                      .manual(.skipDays(from: "2027-01-12", to: "2027-01-13", onlyUnfinished: false, keep: []))]
        let receipts = try await f.store.applyCoachWrites(writes, turnID: turn.id, epoch: epoch, expectedProfileID: f.id)
        // A replay after a lost reply returns the same receipts and changes nothing.
        #expect(try await f.store.applyCoachWrites(writes, turnID: turn.id, epoch: epoch, expectedProfileID: f.id, mode: .replayOnly) == receipts)
        let review = try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview
        #expect(review?.outcome?.skipped == ["2027-01-08", "2027-01-12", "2027-01-13"] && review?.days.count == 3)
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        let restored = try await completeness(f)
        #expect(restored.values.allSatisfy { $0 == .unknown })
    }

    /// "Show me": a card and nothing changed until the person confirms it.
    @Test func reviewListsThenTheCardSkipsWhatIsTicked() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let before = try await completeness(f)
        let (turn, output) = try await ask(f, "review_days", #"{"from_date":null,"to_date":null}"#, reply: "Since Jan 9, 5 days have little or nothing logged. Untick any that were real.")
        #expect(turn.assistantText == "Since Jan 9, 5 days have little or nothing logged. Untick any that were real.")
        #expect(turn.receipts.isEmpty && turn.dayReview?.days.count == 5 && turn.dayReview?.outcome == nil)
        #expect(output.contains(#""saved":false"#) && output.contains(#""count":5"#))
        #expect(try await completeness(f) == before)

        // One day was completed after the list appeared; it no longer matches and is left alone.
        let late = try #require(try await f.store.snapshotForExport().days.first { $0.localDate == "2027-01-13" })
        let added = try await capturedMeal(f.store, text: "Dinner", photos: [], reviewFirst: false, dayID: late.id, at: now, expectedProfileID: f.id)
        let item = FoodItem(name: "Synthetic", quantity: 1, unit: "serving", nutrition: NutritionValues(kcal: 900), provenance: .estimate, reference: "Synthetic")
        try await f.store.applyAnalysis(AnalysisOutput(profileID: f.id, mealID: added.id, submissionID: added.submissions[0].id, baseRevision: 0, items: [item]), expectedProfileID: f.id)

        try await f.store.skipReviewedDays(turnID: turn.id, keep: ["2027-01-09"], expectedProfileID: f.id)
        let outcome = try #require(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome)
        #expect(outcome.skipped == ["2027-01-10", "2027-01-11", "2027-01-14"] && outcome.kept == ["2027-01-09"])
        let after = try await completeness(f)
        #expect(after["2027-01-09"] == .complete && after["2027-01-10"] == .untracked && after["2027-01-13"] == .unknown)

        // Undo by words, through the key the next message's context carries.
        let next = try await capturedTurn(f.store, text: "Undo that", photos: [], at: now, expectedProfileID: f.id)
        let line = try #require(try await f.store.coachContext(turnID: next.id, expectedProfileID: f.id).recentTurns.last?.receipts)
        #expect(line.contains("key=\(turn.id.uuidString)/skip_days") && line.contains("2027-01-10 to 2027-01-11"))
        let (undo, _) = try await ask(f, "undo_change", "{\"operation_key\":\"\(turn.id.uuidString)/skip_days\"}", reply: "Undone.")
        #expect(undo.assistantText == "Undone. Those days count again.")
        let restored = try await completeness(f)
        #expect(restored["2027-01-10"] == .unknown && restored["2027-01-09"] == .unknown)
        let receipt = try #require(try await f.store.coachPage(.latest, expectedProfileID: f.id).exchanges.last?.receipts.first)
        #expect(!CoachReceiptPresentation.showsCard(receipt))
    }

    /// A day the person counted by hand, or logged food on that is still being read, is theirs: the card drops it and never skips it.
    @Test func theCardLeavesDaysThePersonFilledInSince() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "review_days", #"{"from_date":null,"to_date":null}"#, reply: "Untick any that were real.")
        let days = try await f.store.snapshotForExport().days
        let counted = try #require(days.first { $0.localDate == "2027-01-09" }), late = try #require(days.first { $0.localDate == "2027-01-13" })
        let diary = DiaryViewModel(store: f.store); await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection()); await coach.loadTimelineIfNeeded()
        #expect(coach.settledDays(turn.id).isEmpty)

        try await f.store.setCompleteness(dayID: counted.id, .complete, expectedProfileID: f.id)
        _ = try await capturedMeal(f.store, text: "Dinner", photos: [], reviewFirst: false, dayID: late.id, at: now, expectedProfileID: f.id)
        await coach.refreshLinks()
        #expect(coach.settledDays(turn.id) == ["2027-01-09", "2027-01-13"])

        try await f.store.skipReviewedDays(turnID: turn.id, keep: [], expectedProfileID: f.id)
        #expect(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome?.skipped == ["2027-01-10", "2027-01-11", "2027-01-14"])
        let after = try await completeness(f)
        #expect(after["2027-01-09"] == .complete && after["2027-01-13"] == .unknown)
    }

    /// Days named in words may hold a day counted by hand; after Undo the card can still skip it again.
    @Test func undoneDaysCanBeSkippedAgainFromTheCard() async throws {
        let f = try await fixture(["2027-01-12": .kept(2_100), "2027-01-13": .kcal(999)]); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":false,"from_date":"2027-01-12","to_date":"2027-01-13"}"#, reply: "Done.")
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        #expect(try await completeness(f)["2027-01-12"] == .complete)
        try await f.store.skipReviewedDays(turnID: turn.id, keep: [], expectedProfileID: f.id)
        #expect(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome?.skipped == ["2027-01-12", "2027-01-13"])
    }

    /// A day known to be counted by hand still leaves the card once new food on it is being read.
    @Test func newFoodOnACountedDayTakesItOffTheCard() async throws {
        let f = try await fixture(["2027-01-12": .kept(2_100), "2027-01-13": .kcal(999)]); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":false,"from_date":"2027-01-12","to_date":"2027-01-13"}"#, reply: "Done.")
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        let counted = try #require(try await f.store.snapshotForExport().days.first { $0.localDate == "2027-01-12" })
        _ = try await capturedMeal(f.store, text: "Dinner", photos: [], reviewFirst: false, dayID: counted.id, at: now, expectedProfileID: f.id)
        try await f.store.skipReviewedDays(turnID: turn.id, keep: [], expectedProfileID: f.id)
        #expect(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome?.skipped == ["2027-01-13"])
    }

    /// A card that has not refreshed yet can send the same tap twice.
    @Test func repeatingAFinishedSkipOrUndoIsNotAnError() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "review_days", #"{"from_date":null,"to_date":null}"#, reply: "Untick any that were real.")
        let diary = DiaryViewModel(store: f.store); await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection())
        func settle() async {
            #expect(coach.isChangingDays(turn.id), "the swapped card ignores the rest of a double tap")
            while coach.isChangingDays(turn.id) { try? await Task.sleep(for: .milliseconds(20)) }
        }
        for _ in 0..<2 { _ = await coach.skipReviewedDays(turn.id); await settle(); #expect(diary.errorMessage == nil) }
        #expect(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome != nil)
        for _ in 0..<2 { _ = await coach.undoDaySkip(turn.id); await settle(); #expect(diary.errorMessage == nil) }
        #expect(try await exportedTurn(f.store, turnID: turn.id, expectedProfileID: f.id).dayReview?.outcome == nil)
    }

    /// A row the skip added may have gained records or a mention in the chat; removing it then would break them and every later export.
    @Test func undoKeepsAnAddedDayThatIsInUse() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":true}"#, reply: "Done.")
        let day = try #require(try await f.store.snapshotForExport().days.first { $0.localDate == "2027-01-11" })
        _ = try await ask(f, "set_day_coverage", #"{"local_date":"2027-01-11","skipped":true}"#, reply: "Done.")
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        let after = try await f.store.snapshotForExport()
        #expect(after.days.first { $0.id == day.id }?.completeness == .unknown)
        #expect(!after.days.contains { $0.localDate == "2027-01-14" })
        try after.validate()
    }

    /// A hand-entered meal keeps naming the day it was entered on, even after it moves away.
    @Test func undoKeepsAnAddedDayAMovedMealStillNames() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":true}"#, reply: "Done.")
        let days = try await f.store.snapshotForExport().days
        let added = try #require(days.first { $0.localDate == "2027-01-11" }), other = try #require(days.first { $0.localDate == "2027-01-12" })
        let selection = try await f.store.selectionOwnership(expectedProfileID: f.id), mealID = UUID()
        let item = FoodItem(name: "Synthetic", quantity: 1, unit: "serving", nutrition: NutritionValues(kcal: 300), provenance: .user)
        _ = try await f.store.saveManualNutrition(ManualNutritionPayload(profileID: f.id, mealID: mealID, submissionID: UUID(), operation: .create,
            target: .recorded(dayID: added.id, localDate: added.localDate, timeZoneID: added.timeZoneID), capturedAt: now, eatenAt: added.startAt, timePrecision: .dateOnly,
            expectedMealRevision: nil, items: [item]), expectedSelection: selection, expectedProfileID: f.id)
        try await f.store.moveMeal(mealID, to: other.id)
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        let after = try await f.store.snapshotForExport()
        #expect(after.days.contains { $0.id == added.id })
        try after.validate()
    }

    @Test func undoLeavesADayThePersonChangedSince() async throws {
        let f = try await fixture(gap); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":true}"#, reply: "Done.")
        let day = try #require(try await f.store.snapshotForExport().days.first { $0.localDate == "2027-01-09" })
        try await f.store.setCompleteness(dayID: day.id, .complete, expectedProfileID: f.id)
        try await f.store.undoDaySkip(turnID: turn.id, expectedProfileID: f.id)
        #expect(try await completeness(f)["2027-01-09"] == .complete)
    }

    @Test func nothingToSkipIsSaidPlainly() async throws {
        let f = try await fixture(["2027-01-13": .kcal(2_000), "2027-01-14": .kcal(2_000)]); defer { try? FileManager.default.removeItem(at: f.root) }
        let (skip, _) = try await ask(f, "skip_days", #"{"only_unfinished":true}"#, reply: "Done.")
        #expect(skip.assistantText == "There were no days to skip there." && skip.dayReview == nil)
        let (review, output) = try await ask(f, "review_days", "{}", reply: "Nothing to skip, every day looks complete.")
        #expect(review.dayReview == nil && output.contains(#""count":0"#))
    }

    /// Skipping a long gap adds day rows; Coach must still see the recent days and their meals.
    @Test func coachStillReadsRecentMealsAfterALongGapIsSkipped() async throws {
        let f = try await fixture(["2026-12-10": .kcal(1_777), "2027-01-14": .kcal(2_000)]); defer { try? FileManager.default.removeItem(at: f.root) }
        let (turn, _) = try await ask(f, "skip_days", #"{"only_unfinished":true}"#, reply: "Done.")
        #expect(turn.dayReview?.outcome?.skipped.count == 29)
        let next = try await capturedTurn(f.store, text: "Hello", photos: [], at: now, expectedProfileID: f.id)
        let context = try await f.store.coachContext(turnID: next.id, expectedProfileID: f.id)
        #expect(context.days.map(\.localDate) == ["2026-12-10", "2027-01-14", "2027-01-15"] && context.meals.count == 2)
        #expect(try await f.store.diaryHistory(expectedProfileID: f.id).days.map(\.day.localDate) == ["2027-01-15", "2027-01-14", "2026-12-10"])
        #expect(DiaryReport(try await f.store.snapshotForExport(), from: nil, through: nil).days.count == 3)
    }

    @Test func aDayCountedAgainByHandIsNotOfferedAgain() async throws {
        let f = try await fixture(["2027-01-14": .skipped(200)]); defer { try? FileManager.default.removeItem(at: f.root) }
        _ = try await ask(f, "set_day_coverage", #"{"local_date":"2027-01-14","skipped":false}"#, reply: "Done.")
        #expect(try await completeness(f)["2027-01-14"] == .complete)
        #expect(try await f.store.dayReview(from: nil, to: nil, expectedProfileID: f.id).days.isEmpty)
    }

    @Test func toolsStayOutOfTheSharedContract() throws {
        let shared = String(decoding: try CoachTools.declarations(), as: UTF8.self), engine = String(decoding: try CoachTools.declarations(picks: true), as: UTF8.self)
        for name in ["review_days", "skip_days"] { #expect(!shared.contains(name) && engine.contains(name)) }
    }

    @Test(arguments: [#"{}"#, #"{"only_unfinished":"yes"}"#, #"{"only_unfinished":false}"#, #"{"only_unfinished":false,"from_date":"2027-01-02"}"#,
                      #"{"only_unfinished":true,"from_date":"2027-01-09","to_date":"2027-01-01"}"#, #"{"only_unfinished":true,"keep_dates":["someday"]}"#, #"{"only_unfinished":true,"day":"x"}"#])
    func badSkipArgumentsAreRejected(_ arguments: String) {
        #expect(throws: CoachError.invalidArguments) {
            try CoachTools.parse(CoachToolCall(id: "c", callID: "c", name: "skip_days", namespace: "mivu", arguments: arguments), meals: [], evidence: [:], receipts: [])
        }
    }

    @Test func aRestoredTurnCannotCarryABrokenReview() throws {
        func turn(_ review: DayReview) -> CoachTurn { CoachTurn(capturedAt: now, text: "Synthetic", captureTimeZoneID: "UTC", dayReview: review) }
        let day = DayReview.Day(localDate: "2027-01-10", mealCount: 1, kcal: 300)
        _ = try validateCoachTurnFields(turn(DayReview(from: "2027-01-01", to: "2027-01-14", days: [day])))
        for broken in [DayReview(from: "2027-01-01", to: "2027-01-14", days: []), DayReview(from: "2027-01-01", to: "2027-01-14", days: [day, day]),
                       DayReview(from: "2027-01-01", to: "2027-01-14", days: [.init(localDate: "someday", mealCount: 0)]),
                       DayReview(from: "2027-01-01", to: "2027-01-14", days: [day], outcome: .init(skipped: ["2027-01-11"]))] {
            #expect(throws: DiaryError.invalidData) { try validateCoachTurnFields(turn(broken)) }
        }
    }

    @Test func datesReadAsRuns() {
        let dates = ["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-07", "2026-12-31", "2027-01-01"]
        #expect(DayReview.runs(dates).map { [$0.first, $0.last] } == [["2026-12-01", "2026-12-03"], ["2026-12-07", "2026-12-07"], ["2026-12-31", "2027-01-01"]])
        #expect(DayReview.modelDates(dates) == ["2026-12-01 to 2026-12-03", "2026-12-07", "2026-12-31 to 2027-01-01"])
    }
}
