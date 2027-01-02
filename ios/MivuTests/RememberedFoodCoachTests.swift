import Foundation
import Testing
@testable import Mivu

private actor Replies {
    private var replies: [CoachInferenceResult]
    private(set) var sent: [String] = []
    init(_ replies: [CoachInferenceResult]) { self.replies = replies }
    func next(_ input: [CoachInferenceInput]) throws -> CoachInferenceResult {
        sent.append(input.map { if case let .message(_, text, _) = $0 { return text }; if case let .functionOutput(_, output) = $0 { return output }; return "" }.joined(separator: "\n"))
        guard !replies.isEmpty else { throw CoachError.limitExceeded }
        let reply = replies.removeFirst()
        // A real model copies the revision it was sent.
        guard let revision = sent.last?.matches(of: /"diaryRevision":(\d+)/).last?.output.1 else { return reply }
        return CoachInferenceResult(model: reply.model, text: reply.text, calls: reply.calls.map {
            CoachToolCall(id: $0.id, callID: $0.callID, name: $0.name, namespace: $0.namespace, arguments: $0.arguments.replacing("\"SENT\"", with: revision))
        }, outputItems: reply.outputItems)
    }
}

/// Correct a food, let Pip remember it, log it again in a new message, and forget it.
@Suite @MainActor struct RememberedFoodCoachTests {
    private let root = URL.temporaryDirectory.appending(path: "Remembered-" + UUID().uuidString)
    private func opened() async throws -> (DiaryStore, UUID) {
        let store = DiaryStore(directory: root), profile = DiaryProfile(name: "Synthetic")
        _ = try await store.createProfile(profile); _ = try await store.startDay()
        return (store, profile.id)
    }
    private func call(_ name: String, _ args: [String: Any]) throws -> CoachInferenceResult {
        let call = CoachToolCall(id: UUID().uuidString, callID: UUID().uuidString, name: name, namespace: "mivu", arguments: String(decoding: try JSONSerialization.data(withJSONObject: args), as: UTF8.self))
        return CoachInferenceResult(model: "fixture", text: "", calls: [call], outputItems: [])
    }
    private func food(_ name: String, _ quantity: Double, _ unit: String, _ kcal: Double) -> [String: Any] {
        ["name": name, "quantity": quantity, "unit": unit, "kcal": kcal, "carbs": 40, "protein": 8, "fat": 2]
    }
    private func say(_ text: String, _ store: DiaryStore, _ owner: UUID, _ replies: CoachInferenceResult..., then: String = "Done") async throws -> (CoachTurnResult, String) {
        let turn = try await capturedTurn(store, text: text, photos: [], expectedProfileID: owner)
        let model = Replies(replies + [CoachInferenceResult(model: "fixture", text: then, calls: [], outputItems: [])])
        let done = try await CoachEngine(store: store, infer: { input, _ in try await model.next(input) }).run(turnID: turn.id, expectedProfileID: owner)
        return (done, await model.sent.joined(separator: "\n"))
    }
    private func lastItem(_ store: DiaryStore) async throws -> FoodItem { try #require(await store.snapshotForExport().meals.max { $0.capturedAt < $1.capturedAt }?.items.first) }

    @Test func aRememberedValueIsUsedInTheNextMessageUntilItIsForgotten() async throws {
        defer { try? FileManager.default.removeItem(at: root) }
        let (store, owner) = try await opened(), today = ProgressAnalytics.dateLabel(.now, zone: TimeZone.current.identifier)
        func bread() throws -> CoachInferenceResult { try call("log_food", ["target_local_date": today, "items": [food("Bread", 2, "slices", 220)]]) }
        _ = try await say("two slices of bread", store, owner, bread())
        let first = try await lastItem(store)
        #expect(first.nutrition.kcal == 220 && first.remembered == nil)

        let remembered = try await say("Remember bread is 80 kcal a slice", store, owner, call("remember_food", ["name": "Bread", "kcal": 80, "per_quantity": 1, "unit": "slice"]))
        #expect(remembered.0.assistantText == "From now on I’ll use **80 kcal per slice** for Bread." && remembered.0.receipts.first?.dayID == nil)
        #expect(try await store.rememberedFoods(expectedProfileID: owner).map(\.valueText) == ["80 kcal per slice"])

        let logged = try await say("two slices of bread", store, owner, bread())
        let second = try await lastItem(store)
        #expect(second.nutrition.kcal == 160 && abs((second.nutrition.carbs ?? 0) - 40 * 160 / 220) < 0.001 && second.remembered == true)
        #expect(logged.1.contains("\"rememberedFoods\"") && logged.1.contains("Calories they state now win"))
        let receipt = DiaryDatabase.coachCommittedReceipt(try #require(logged.0.receipts.first))
        #expect(receipt.items.first?.ownCalories == .remembered && receipt.items.first?.ownValue?.valueText == "80 kcal per slice")
        // What was logged before keeps its calories.
        #expect(try await store.snapshotForExport().meals.flatMap(\.items).compactMap(\.nutrition.kcal).sorted() == [160, 220])

        _ = try await say("two slices of bread, this one was 120 each", store, owner, call("log_food", ["target_local_date": today, "items": [food("Bread", 2, "slices", 240)]]))
        #expect(try await lastItem(store).nutrition.kcal == 240)

        let forgotten = try await say("forget my bread", store, owner, call("forget_food", ["name": "breads"]))
        #expect(forgotten.0.assistantText == "I no longer remember calories for Bread.")
        _ = try await say("two slices of bread", store, owner, bread())
        #expect(try await lastItem(store).nutrition.kcal == 220)
    }

    @Test func otherFoodsStayOnThePhoneUnlessAsked() async throws {
        defer { try? FileManager.default.removeItem(at: root) }
        let (store, owner) = try await opened()
        try await store.changeRememberedFoods(expectedProfileID: owner) { $0.remember(RememberedFood(name: "Oat milk", kcal: 45, per: 100, unit: "ml")!) }
        let unrelated = try await say("How was my week?", store, owner, call("get_preferences", [:]), then: "Fine.")
        #expect(!unrelated.1.contains("Oat milk") && !unrelated.1.contains("rememberedFoods"))
        let changed = try await say("I am vegetarian", store, owner, call("get_preferences", [:]), call("update_preferences", ["expected_diary_revision": "SENT", "preferences": "Vegetarian"]))
        #expect(!changed.1.contains("Oat milk"))
        #expect(try await store.rememberedFoods(expectedProfileID: owner).count == 1)
        let asked = try await say("What do you remember?", store, owner, call("get_remembered_foods", [:]), then: "Oat milk is 45 kcal per 100 ml.")
        // Without the "per 100" in what was sent, this correct answer is refused as an unknown number.
        #expect(asked.1.contains("Oat milk") && asked.0.assistantText == "Oat milk is 45 kcal per 100 ml.")
    }

    @Test func forgettingAFoodPipDoesNotKnowSavesNothing() async throws {
        defer { try? FileManager.default.removeItem(at: root) }
        let (store, owner) = try await opened()
        let done = try await say("forget my bread", store, owner, call("forget_food", ["name": "Bread"]), then: "I had no value for bread.")
        #expect(done.0.receipts.isEmpty && done.1.contains("\"saved\":false"))
    }

    @Test func theOnDeviceCoachRemembersUsesListsAndForgets() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        defer { try? FileManager.default.removeItem(at: root) }
        let (store, owner) = try await opened()
        func say(_ text: String) async throws -> String? {
            let turn = try await capturedTurn(store, text: text, photos: [], expectedProfileID: owner)
            return try await CoachEngine(store: store, infer: { input, tools in
                try await AppleInference.respondLocally(input, namespace: tools, pick: { _, _ in 0 }) { _ in
                    AppleInference.LocalTurn(intent: .log, foods: [.init(name: "bread", searchName: "bread", quantity: 2, unit: "slice", kcal: 220, carbs: 40, protein: 8, fat: 2,
                                                                         kcalPer100g: 265, carbsPer100g: 49, proteinPer100g: 9, fatPer100g: 3)], editFood: nil, editQuantity: nil)
                }
            }).run(turnID: turn.id, expectedProfileID: owner).assistantText
        }
        #expect(try await say("What do you remember?") == "I don’t remember calories for any food yet.")
        #expect(try await say("forget bread")?.hasPrefix("I don’t remember calories for that food") == true)
        #expect(try await say("Remember that bread is 80 kcal per slice") == "From now on I’ll use **80 kcal per slice** for bread.")
        _ = try await say("two slices of bread")
        #expect(try await lastItem(store).nutrition.kcal == 160)
        #expect(try await say("What do you remember?") == "bread: 80 kcal per slice")
        #expect(try await say("remember bread is 80 kcal")?.hasPrefix("Tell me the food") == true)
        #expect(try await say("forget my bread") == "I no longer remember calories for bread.")
        _ = try await say("two slices of bread")
        #expect(try await lastItem(store).nutrition.kcal == 220)
    }

    @Test(arguments: [
        ("Remember my oat milk is 45 kcal per 100 ml", "oat milk", 45.0, "ml"), ("remember that a slice of bread is 80 calories", "bread", 80, "slice"),
        ("Remember: bread 160 kcal for 2 slices.", "bread", 80, "slice"), ("Remember a banana is 105 kcal", "banana", 105, "piece"), ("remember oat milk, 45kcal/100ml", "oat milk", 45, "ml"), ("remember milk 3% has 60 kcal in 100 ml", "milk 3%", 60, "ml"),
        ("Recuerda que mi pan tiene 80 calorías por rebanada", "pan", 80, "slice"), ("Recuerda que la leche de avena es 45 kcal por 100 ml", "leche de avena", 45, "ml"),
        ("Запомни, что мой хлеб это 80 ккал на ломтик", "хлеб", 80, "slice"), ("Запомни: овсяное молоко 45 ккал на 100 мл", "овсяное молоко", 45, "ml"),
        ("תזכור שלחם הוא 80 קלוריות לפרוסה", "לחם", 80, "slice"), ("תזכרי שחלב שיבולת שועל שלי הוא 45 קק״ל ל-100 מ״ל", "חלב שיבולת שועל", 45, "ml"),
    ])
    func onDeviceWordingInFourLanguages(_ message: String, _ name: String, _ kcal: Double, _ unit: String) {
        guard case .remember(let food) = LocalMemoryRequest.read(message) else { Issue.record("\(message): \(String(describing: LocalMemoryRequest.read(message)))"); return }
        #expect(food.name == name && food.kcal == kcal && food.unit == unit)
    }

    @Test(arguments: [("forget my bread", "bread"), ("Olvida el pan", "pan"), ("забудь про хлеб", "хлеб"), ("תשכח את הלחם", "לחם"), ("Forget the bread value", "bread")])
    func onDeviceForgetting(_ message: String, _ name: String) { #expect(LocalMemoryRequest.read(message) == .forget(name)) }

    @Test(arguments: ["I forgot to log bread", "two slices of bread", "remember to drink water", "I can’t remember what I ate", "no recuerdo", "80 kcal per slice",
                      "what did I eat yesterday? I can’t remember", "מה אכלתי אתמול, אני לא זוכר", "remember to add 2 eggs, 140 kcal", "Recuerda añadir 2 huevos, 140 kcal",
                      "תזכור להוסיף 2 ביצים, 140 קלוריות", "forget it", "forget breakfast", "forget the last meal"])
    func otherMessagesGoToTheModel(_ message: String) { #expect(LocalMemoryRequest.read(message) == nil) }

    @Test(arguments: ["remember bread is 80 kcal", "remember I ate 200 kcal of chips", "תזכור שלחם הוא 80 קלוריות"])
    func aRequestWithoutAnAmountAsksForIt(_ message: String) { #expect(LocalMemoryRequest.read(message) == .unclear) }

    @Test(arguments: ["What do you remember?", "what foods do you remember", "¿Qué recuerdas?", "Что ты помнишь?", "מה אתה זוכר?"])
    func askingForTheList(_ message: String) { #expect(LocalMemoryRequest.read(message) == .list) }
}

/// The value lives in the profile, so it goes wherever the profile goes.
struct RememberedFoodArchiveTests {
    @Test func aDiaryFromBeforeOpensAndKeepsEverything() throws {
        let old = #"{"id":"6F9619FF-8B86-D011-B42D-00C04FC964FF","name":"Synthetic","language":"he","timeZoneID":"Asia/Jerusalem","preferences":"No pork"}"#
        let profile = try JSONDecoder().decode(DiaryProfile.self, from: Data(old.utf8))
        #expect(profile.rememberedFoods == nil && profile.preferences == "No pork" && profile.language == "he")
        // Nothing is written for a diary that does not use it, so its archive is the same as before.
        #expect(!String(decoding: try JSONEncoder().encode(profile), as: UTF8.self).contains("rememberedFoods"))
    }

    @Test func valuesSurviveExportImportAndDeletionTakesThem() async throws {
        let root = URL.temporaryDirectory.appending(path: "RememberedArchive-" + UUID().uuidString), other = root.appending(path: "other"); defer { try? FileManager.default.removeItem(at: root) }
        let store = DiaryStore(directory: root.appending(path: "one")), profile = DiaryProfile(name: "Synthetic")
        _ = try await store.createProfile(profile); _ = try await store.startDay()
        try await store.changeRememberedFoods(expectedProfileID: profile.id) { $0.remember(RememberedFood(name: "Bread", kcal: 80, per: 1, unit: "slice")!) }
        let exported = try await store.snapshotForExport()
        let copy = try JSONDecoder().decode(DiarySnapshot.self, from: JSONEncoder().encode(exported))
        let second = DiaryStore(directory: other)
        _ = try await second.importProfile(copy)
        #expect(try await second.rememberedFoods(expectedProfileID: profile.id) == exported.profile.rememberedFoods)
        try await second.deleteProfile(profile.id)
        #expect(try await second.profiles().isEmpty)
    }

    @Test func aBrokenValueIsRefusedRatherThanStored() async throws {
        let root = URL.temporaryDirectory.appending(path: "RememberedBad-" + UUID().uuidString); defer { try? FileManager.default.removeItem(at: root) }
        let store = DiaryStore(directory: root), profile = DiaryProfile(name: "Synthetic")
        _ = try await store.createProfile(profile)
        await #expect(throws: DiaryError.invalidData) { try await store.changeRememberedFoods(expectedProfileID: profile.id) { profile in
            var food = RememberedFood(name: "Bread", kcal: 80, per: 1, unit: "slice")!; food.kcal = -5; profile.rememberedFoods = [food]
        } }
        #expect(try await store.rememberedFoods(expectedProfileID: profile.id).isEmpty)
    }
}
