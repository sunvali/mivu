import Foundation
import Testing
@testable import Mivu

private actor PickReplies {
    var results: [CoachInferenceResult]
    var inputs: [[CoachInferenceInput]] = []
    var tools: [Data] = []
    init(_ results: [CoachInferenceResult]) { self.results = results }
    func infer(_ input: [CoachInferenceInput], _ tools: Data) throws -> CoachInferenceResult {
        inputs.append(input); self.tools.append(tools)
        guard !results.isEmpty else { throw CoachError.limitExceeded }
        return results.removeFirst()
    }
}

// File scope, so test arguments can read them outside the main actor.
private let salmon = #"{"name":"Grilled salmon","reason":"High in protein and light.","kcal":520,"carbs":20,"protein":38,"fat":30}"#
private let salad = #"{"name":"Caesar salad","reason":"Lighter, leaves room for dinner.","kcal":350,"carbs":14,"protein":12,"fat":27}"#
private let options = #"{"options":[\#(salmon),\#(salad)]}"#

@Suite @MainActor struct CoachPicksTests {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    private func fixture() async throws -> (DiaryStore, DiaryProfile, URL) {
        let root = URL.temporaryDirectory.appending(path: "CoachPicks-" + UUID().uuidString)
        let clock = now
        let store = DiaryStore(directory: root, currentTime: { clock }); let profile = DiaryProfile(name: "Synthetic")
        _ = try await store.createProfile(profile); _ = try await store.startDay(at: now)
        return (store, profile, root)
    }
    private func call(_ name: String, _ args: String, id: String = "call1") -> CoachToolCall {
        CoachToolCall(id: id, callID: id, name: name, namespace: "mivu", arguments: args)
    }
    private func result(_ calls: [CoachToolCall] = [], text: String = "") -> CoachInferenceResult {
        CoachInferenceResult(model: "fixture", text: text, calls: calls, outputItems: [])
    }
    private func parse(_ arguments: String, watched: [String] = []) throws -> [CoachPick] {
        guard case .suggest(let picks) = try CoachTools.parse(call("suggest_options", arguments), meals: [], evidence: [:], receipts: [], watched: watched) else {
            throw CoachError.invalidTool
        }
        return picks
    }
    /// One finished exchange whose reply carries the two synthetic picks.
    private func suggested(_ store: DiaryStore, _ profile: DiaryProfile, reply: String = "Go for the salmon.") async throws -> (CoachTurn, PickReplies) {
        let turn = try await capturedTurn(store, text: "What should I order?", photos: [], at: now, expectedProfileID: profile.id)
        let replies = PickReplies([result([call("suggest_options", options)]), result(text: reply)])
        _ = try await CoachEngine(store: store, infer: { try await replies.infer($0, $1) }).run(turnID: turn.id, expectedProfileID: profile.id)
        return (turn, replies)
    }

    @Test func validOptionsParse() throws {
        let picks = try parse(options)
        #expect(picks.map(\.name) == ["Grilled salmon", "Caesar salad"])
        #expect(picks[0].nutrition == NutritionValues(kcal: 520, carbs: 20, protein: 38, fat: 30))
        #expect(picks[0].reason == "High in protein and light." && picks[0].checks == nil && picks[0].groups == nil)
        let unknown = try parse(#"{"options":[{"name":"Soup","reason":"Warm and light.","kcal":null,"carbs":null,"protein":null,"fat":null},\#(salad)]}"#)
        #expect(unknown[0].nutrition == NutritionValues())
        // A menu's own digits stay in the name; only the reason may not carry a number.
        #expect(try parse(#"{"options":[{"name":"12-inch pizza","reason":"Filling."},\#(salad)]}"#)[0].name == "12-inch pizza")
    }

    @Test(arguments: [
        #"{"options":[\#(salmon)]}"#,
        #"{"options":[\#(salmon),\#(salad),{"name":"A","reason":"Fits."},{"name":"B","reason":"Fits."},{"name":"C","reason":"Fits."}]}"#,
        #"{"options":[{"name":" ","reason":"Fits."},\#(salad)]}"#,
        #"{"options":[{"name":"\#(String(repeating: "x", count: 61))","reason":"Fits."},\#(salad)]}"#,
        #"{"options":[{"name":"caesar SALAD","reason":"Fits."},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Only 400 kcal."},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Fits.\nSafe."},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"\#(String(repeating: "x", count: 121))"},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Fits.","kcal":5001},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Fits.","carbs":-1},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Fits.","kcal":"many"},\#(salad)]}"#,
        #"{"options":[{"name":"Burger","reason":"Fits.","safe":true},\#(salad)]}"#,
        #"{"options":[{"name":"Burger"},\#(salad)]}"#,
        #"{"options":"salmon"}"#, #"{}"#, #"{"options":[\#(salmon),\#(salad)],"note":"x"}"#
    ]) func badOptionsAreRejected(_ arguments: String) {
        #expect(throws: CoachError.invalidArguments) { try parse(arguments) }
    }

    /// For someone who watches gluten an option with no gluten mark would read as fine to eat, so it is never shown.
    @Test func aWatchedSubjectNeedsACheckOnEveryOption() throws {
        #expect(throws: CoachError.invalidArguments) { try parse(options, watched: ["gluten"]) }
        func marked(_ level: String) -> String {
            #"{"options":[{"name":"Pasta","reason":"Filling.","checks":[{"about":"gluten","level":"contains","reason":"Wheat pasta."}]},{"name":"Steak","reason":"High in protein.","checks":[{"about":"gluten","level":"\#(level)","reason":"The kitchen is unknown."}]}]}"#
        }
        #expect(try parse(marked("may"), watched: ["gluten"]).map { $0.checks?.first?.level } == [.contains, .may])
        // A check the app cannot read is dropped by the shared parser, which leaves that option unmarked.
        #expect(throws: CoachError.invalidArguments) { try parse(marked("safe"), watched: ["gluten"]) }
        #expect(try parse(marked("safe")).last?.checks == nil)
    }

    @Test func toolIsSentOnlyByTheEngine() async throws {
        #expect(!String(decoding: try CoachTools.declarations(), as: UTF8.self).contains("suggest_options"))
        #expect(String(decoding: try CoachTools.declarations(picks: true), as: UTF8.self).contains("suggest_options"))
        let (store, profile, root) = try await fixture(); defer { try? FileManager.default.removeItem(at: root) }
        let (_, replies) = try await suggested(store, profile)
        #expect(String(decoding: try #require(await replies.tools.first), as: UTF8.self).contains("suggest_options"))
        guard case .message(role: .developer, let rules, _) = await replies.inputs[0][0] else { Issue.record("The rules lead the request"); return }
        #expect(rules.hasSuffix(CoachPicks.instruction))
    }

    @Test func picksAreStoredEchoedAndGroundTheReply() async throws {
        let (store, profile, root) = try await fixture(); defer { try? FileManager.default.removeItem(at: root) }
        // 520 appears nowhere but in the echoed options, so the reply shows only if the echo grounds it.
        let (turn, replies) = try await suggested(store, profile, reply: "Go for the salmon at 520 kcal.")
        let snapshot = try await store.snapshotForExport()
        let stored = try #require(snapshot.coachTurns.first { $0.id == turn.id })
        #expect(stored.state == .completed && stored.assistantText == "Go for the salmon at 520 kcal.")
        #expect(stored.picks == (try parse(options)))
        // Nothing was eaten: no receipt, no meal.
        #expect(stored.receipts.isEmpty && snapshot.meals.isEmpty)
        let echoed = await replies.inputs[1].compactMap { input -> String? in if case .functionOutput(_, let output) = input { output } else { nil } }
        #expect(echoed.count == 1 && echoed[0].contains(#""logged":false"#) && echoed[0].contains("Grilled salmon") && echoed[0].contains("520"))
        let page = try await store.coachPage(.latest, expectedProfileID: profile.id)
        #expect(page.exchanges.last?.picks == stored.picks)
    }

    @Test func aLaterTurnReadsThePicksFromHistoryAndFromAReply() async throws {
        let (store, profile, root) = try await fixture(); defer { try? FileManager.default.removeItem(at: root) }
        let (turn, _) = try await suggested(store, profile)
        let line = "[picks Grilled salmon | kcal 520 carbs 20 protein 38 fat 30; Caesar salad | kcal 350 carbs 14 protein 12 fat 27]"
        let typed = try await capturedTurn(store, text: "I had the salmon", photos: [], at: now, expectedProfileID: profile.id)
        let history = try await store.coachContext(turnID: typed.id, expectedProfileID: profile.id).recentTurns
        #expect(history.last?.receipts == line)
        #expect(CoachEngine.historyMessages(history).contains { if case .message(role: .assistant, let text, _) = $0 { text.hasSuffix(line) } else { false } })
        let prepared = try await store.coachCapturePreparation(at: now, expectedProfileID: profile.id)
        let reply = CoachReply(target: .message(turnID: turn.id, fromPip: true), excerpt: "Go for the salmon.")
        let tapped = try await store.captureCoachSubmission(
            try CoachSubmissionPayload(submissionID: UUID(), text: "I had Grilled salmon", attachments: [], context: prepared.context, reply: reply),
            expectedSelection: prepared.ownership, expectedProfileID: profile.id)
        #expect(try await store.coachContext(turnID: tapped.id, expectedProfileID: profile.id).replyTo?.turn?.receipts == line)
    }

    @Test func picksLineCarriesMarksAndGroupsButNoReasons() {
        let pick = CoachPick(name: "Schnitzel", reason: "Filling.", nutrition: NutritionValues(kcal: 640.5, protein: 41),
                             checks: [FoodCheck(about: "gluten", level: .contains, reason: "Breaded.")], groups: ["protein", "carb"])
        let free = CoachPick(name: "Green salad", reason: "Free.", nutrition: NutritionValues(), groups: [])
        #expect(CoachPicks.line([pick, free]) == "[picks Schnitzel | kcal 640.5 protein 41 | gluten contains | groups protein,carb; Green salad | free food]")
    }

    /// The card is history: completing the turn again must not drop it, and a retry starts clean.
    @Test func completedTurnKeepsItsPicksAndARetryClearsThem() async throws {
        let (store, profile, root) = try await fixture(); defer { try? FileManager.default.removeItem(at: root) }
        let (turn, _) = try await suggested(store, profile)
        func picks() async throws -> [CoachPick]? { try await store.snapshotForExport().coachTurns.first { $0.id == turn.id }?.picks }
        try await store.completeCoachTurn(turnID: turn.id, assistantText: "Completed again", expectedProfileID: profile.id)
        try await store.setCoachTurnState(turnID: turn.id, state: .completed, expectedProfileID: profile.id)
        #expect(try await picks()?.count == 2)
        try await store.setCoachTurnState(turnID: turn.id, state: .needsRetry, expectedProfileID: profile.id)
        #expect(try await picks() == nil)
    }

    @Test func aRestoredTurnCannotCarryAnUnboundedCard() throws {
        let pick = CoachPick(name: "Soup", reason: "Warm.", nutrition: NutritionValues(kcal: 200))
        func turn(_ picks: [CoachPick]) -> CoachTurn { CoachTurn(capturedAt: now, text: "Synthetic", captureTimeZoneID: "UTC", picks: picks) }
        _ = try validateCoachTurnFields(turn([pick, pick]))
        #expect(throws: DiaryError.invalidData) { try validateCoachTurnFields(turn(Array(repeating: pick, count: 5))) }
        var long = pick; long.reason = String(repeating: "x", count: 5000)
        #expect(throws: DiaryError.invalidData) { try validateCoachTurnFields(turn([long, pick])) }
    }
}
