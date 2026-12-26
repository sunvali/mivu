import Foundation
import Testing
@testable import Mivu

/// A correction changes the food it is about, or changes nothing: it never logs a second one.
struct AppleCorrectionTests {
    @available(iOS 27.0, *) private typealias Fix = AppleInference.LocalFix
    private static func food(_ name: String, _ quantity: Double, _ unit: String, _ kcal: Double, carbs: Double = 10) -> FoodItem {
        FoodItem(name: name, quantity: quantity, unit: unit, nutrition: NutritionValues(kcal: kcal, carbs: carbs, protein: 4, fat: 2), provenance: .estimate, reference: "Synthetic")
    }

    // MARK: What a message changes; each reading is what the real model returned.

    @available(iOS 27.0, *) private func change(_ item: FoodItem, _ message: String, _ change: Fix.Change, _ number: Double, _ unit: String) async throws -> AppleInference.FoodCorrection? {
        try await AppleInference.correction(of: item, message: message) { _, _ in Fix(change: change, number: number, unit: unit) }
    }

    @Test func readsAmountsAndCalories() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let toast = Self.food("Toast", 2, "slice", 43), butter = Self.food("Butter", 1, "tablespoon", 104), rice = Self.food("Rice", 200, "g", 260)
        #expect(try await change(toast, "About the Toast from Tue 22 Dec: 2 slices of toast are about 160 kcal", .total, 2, "slice") == .init(kcal: 160))
        #expect(try await change(toast, "1 slice, 80 kcal", .total, 1, "slice") == .init(quantity: 1, kcal: 80))
        #expect(try await change(toast, "I only had one slice of toast, not two", .share, 1, "slice") == .init(quantity: 1))
        for message in ["just one", "comí solo una rebanada", "съел только один кусок", "אכלתי רק פרוסה אחת", "only a slice"] {
            #expect(try await change(toast, message, .total, 1, "slice") == .init(quantity: 1), "\(message)")
        }
        #expect(try await change(toast, "one more slice", .more, 1, "slice") == .init(quantity: 3))
        #expect(try await change(toast, "I had half a slice", .share, 0.5, "slice") == .init(quantity: 0.5))
        #expect(try await change(rice, "I ate half", .share, 0.5, "g") == .init(quantity: 100))
        #expect(try await change(rice, "150g", .total, 150, "g") == .init(quantity: 150))
        #expect(try await change(butter, "it was only one teaspoon", .share, 1, "teaspoon") == .init(quantity: 1, unit: "teaspoon"))
        #expect(try await change(toast, "delete it", .remove, 0, "") == .init(removes: true))
    }

    @Test func aCountedFoodCanBeItsOwnUnit() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let eggs = Self.food("boiled eggs", 2, "pieces", 140)
        #expect(try await change(eggs, "make it three eggs", .total, 3, "eggs") == .init(quantity: 3))
        #expect(try await change(eggs, "one more egg", .more, 1, "egg") == .init(quantity: 3))
        #expect(try await change(Self.food("eggs", 2, "large", 140), "I only had 1 egg", .total, 1, "egg") == .init(quantity: 1))
        #expect(try await change(Self.food("ביצים", 2, "יחידות", 140), "רק ביצה אחת", .total, 1, "ביצה") == .init(quantity: 1))
        #expect(try await change(Self.food("яйца", 2, "штуки", 140), "только 1 яйцо", .total, 1, " яйцо") == .init(quantity: 1))
        #expect(try await change(Self.food("egg sandwich", 1, "piece", 300), "it had 2 eggs", .total, 2, "eggs") == nil, "Not two sandwiches")
        #expect(try await change(Self.food("Chips", 1, "bag", 150), "3 chips", .total, 3, "chips") == nil, "Not three bags")
        #expect(try await change(Self.food("Chicken", 200, "g", 330), "one chicken", .total, 1, "chicken") == nil, "Not one gram")
        #expect(try await change(Self.food("Chicken", 1, "piece", 200), "with 3 chips", .total, 3, "chips") == nil, "Not three chickens")
    }

    @Test func caloriesAloneNeverAskTheModelForAnAmount() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let toast = Self.food("Toast", 2, "slice", 43)
        for message in ["it's about 160 kcal", "calories: 160", "change the calories to 160.", "תשנה את הקלוריות ל-160", "it was 160 calories", "זה 160 קלוריות", "son 160 calorías", "это 160 ккал"] {
            let result = try await AppleInference.correction(of: toast, message: message) { _, text in
                Issue.record("Asked about \(text)"); return Fix(change: .total, number: 160, unit: "slice")
            }
            #expect(result == .init(kcal: 160), "\(message)")
        }
    }

    @Test func unclearMessagesChangeNothing() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let toast = Self.food("Toast", 2, "slice", 43), chicken = Self.food("Chicken", 200, "g", 330)
        #expect(try await change(toast, "the calories are wrong, I only had 1 slice", .total, 1, "slice") == nil, "Not 1 kcal")
        #expect(try await change(toast, "the calories are wrong it was 1 slice", .total, 1, "slice") == nil, "Not 1 kcal")
        #expect(try await change(toast, "one more slice, 240 kcal", .more, 1, "slice") == nil, "Not down to one slice")
        #expect(try await change(toast, "why so low?", .unclear, 0, "") == nil)
        #expect(try await change(toast, "80 kcal per slice", .total, 1, "slice") == nil)
        #expect(try await change(toast, "one cup", .total, 1, "cup") == nil)
        #expect(try await change(toast, "it was 3", .total, 5, "slice") == nil, "The number is not in the message")
        #expect(try await change(chicken, "it has 60 g protein", .total, 60, "g") == nil)
        // Measured misreadings: another food as more of this one, and invented grams.
        #expect(try await change(toast, "add cheese", .more, 1, "slice") == nil)
        #expect(try await change(toast, "add cheese", .total, 1, "slice") == nil)
        #expect(try await change(toast, "it was rye bread", .remove, 0, "bread") == nil)
        #expect(try await change(toast, "I ate another slice", .total, 1, "slice") == nil)
        #expect(try await change(chicken, "one cup", .total, 80, "g") == nil)
        #expect(try await change(chicken, "I ate half", .share, 40, "g") == nil)
        #expect(try await change(toast, "2 slices", .total, 2, "slice") == nil, "Already saved that way")
    }

    // MARK: What reaches the diary

    @available(iOS 27.0, *) private func setUp(_ foods: [FoodItem]) async throws -> (store: DiaryStore, profile: UUID, root: URL) {
        let root = URL.temporaryDirectory.appending(path: "AppleCorrection-" + UUID().uuidString)
        let store = DiaryStore(directory: root), profile = DiaryProfile(name: "Synthetic")
        _ = try await store.createProfile(profile); _ = try await store.startDay()
        let turn = try await capturedTurn(store, text: "breakfast " + foods.map(\.name).joined(separator: " "), photos: [], expectedProfileID: profile.id)
        _ = try await CoachEngine(store: store, infer: { input, tools in
            try await AppleInference.respondLocally(input, namespace: tools, pick: { _, _ in 0 }) { _ in
                AppleInference.LocalTurn(intent: .log, foods: foods.map { .init(name: $0.name, searchName: $0.name, quantity: $0.quantity, unit: $0.unit, kcal: $0.nutrition.kcal!, carbs: 1, protein: 1, fat: 1, kcalPer100g: 0, carbsPer100g: 0, proteinPer100g: 0, fatPer100g: 0) },
                                         editFood: nil, editQuantity: nil)
            }
        }).run(turnID: turn.id, expectedProfileID: profile.id)
        return (store, profile.id, root)
    }
    @available(iOS 27.0, *) private func send(_ text: String, reply: CoachReply?, turn: AppleInference.LocalTurn? = nil, fix: Fix? = nil, _ store: DiaryStore, _ profile: UUID) async throws -> CoachTurnResult {
        let prepared = try await store.coachCapturePreparation(at: Date(), expectedProfileID: profile), id = UUID()
        let payload = try CoachSubmissionPayload(submissionID: id, text: text, attachments: [], context: prepared.context, reply: reply)
        _ = try await store.captureCoachSubmission(payload, expectedSelection: prepared.ownership, expectedProfileID: profile)
        return try await CoachEngine(store: store, infer: { input, tools in
            try await AppleInference.respondLocally(input, namespace: tools, pick: { _, _ in 0 },
                generate: { _ in guard let turn else { Issue.record("A known food needs no general reading"); throw CoachError.invalidArguments }; return turn },
                read: { _, _ in guard let fix else { Issue.record("Nothing to read"); throw CoachError.invalidArguments }; return fix })
        }).run(turnID: id, expectedProfileID: profile)
    }
    private func meals(_ store: DiaryStore) async throws -> [DiaryMeal] { try await store.snapshotForExport().meals }

    @Test func fixingAFoodChangesThatFoodAndLogsNothing() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Egg", 2, "egg", 140), Self.food("Toast", 2, "slice", 43), Self.food("Butter", 1, "tablespoon", 104)])
        defer { try? FileManager.default.removeItem(at: root) }
        let meal = try #require(try await meals(store).first), toast = meal.items[1], butter = meal.items[2]
        let calories = try await send("About the Toast from Tue 22 Dec: 2 slices of toast are about 160 kcal", reply: CoachReply(target: .item(mealID: meal.id, itemID: toast.id), excerpt: "Toast"),
                                      fix: Fix(change: .total, number: 2, unit: "slice"), store, profile)
        #expect(calories.receipts.count == 1)
        _ = try await send("About the Butter from Tue 22 Dec: it was only one teaspoon", reply: CoachReply(target: .item(mealID: meal.id, itemID: butter.id), excerpt: "Butter"),
                           fix: Fix(change: .share, number: 1, unit: "teaspoon"), store, profile)
        var saved = try await meals(store)
        #expect(saved.count == 1 && saved[0].items.map(\.name) == ["Egg", "Toast", "Butter"])
        #expect(saved[0].items[1].nutrition.kcal == 160 && saved[0].items[1].quantity == 2)
        #expect(saved[0].items[2].unit == "teaspoon" && abs((saved[0].items[2].nutrition.kcal ?? 0) - 104.0 / 3) < 0.01)
        let removal = try await send("delete it", reply: CoachReply(target: .item(mealID: meal.id, itemID: toast.id), excerpt: "Toast"), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        #expect(removal.assistantText == "Removed Toast.")
        saved = try await meals(store)
        #expect(saved.count == 1 && saved[0].items.map(\.name) == ["Egg", "Butter"])
    }

    @Test @MainActor func aRemovalCardStillKnowsItsMeal() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Egg", 2, "egg", 140), Self.food("Butter", 1, "tablespoon", 104)]); defer { try? FileManager.default.removeItem(at: root) }
        let meal = try #require(try await meals(store).first)
        let done = try await send("delete it", reply: CoachReply(target: .item(mealID: meal.id, itemID: meal.items[1].id), excerpt: "Butter"), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        let diary = DiaryViewModel(store: store); await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: ChatGPTConnection(), inference: { { _, _ in throw CoachError.limitExceeded } })
        await coach.loadTimelineIfNeeded(); await coach.timeline?.loadLatest(); await coach.refreshLinks()
        let receipt = DiaryDatabase.coachCommittedReceipt(try #require(done.receipts.first))
        guard case .meal(let current, _) = coach.receiptTarget(receipt) else { Issue.record("The card says its record is unavailable"); return }
        #expect(current.items.map(\.name) == ["Egg"])
    }

    @Test func aFixItCannotMakeSaysSoAndChangesNothing() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Toast", 2, "slice", 43)]); defer { try? FileManager.default.removeItem(at: root) }
        let before = try await meals(store), toast = before[0].items[0]
        let result = try await send("it was rye bread", reply: CoachReply(target: .item(mealID: before[0].id, itemID: toast.id), excerpt: "Toast"), fix: Fix(change: .differentFood, number: 0, unit: ""), store, profile)
        #expect(result.state == .completed && result.receipts.isEmpty && result.assistantText?.hasPrefix("I couldn't do that.") == true)
        // Typed without a quote: another food's name is not a new meal either.
        let tuna = try await send("that was tuna not chicken", reply: nil, turn: .init(intent: .edit, foods: [.init(name: "tuna", searchName: "tuna", quantity: 1, unit: "can", kcal: 100, carbs: 0, protein: 20, fat: 1, kcalPer100g: 100, carbsPer100g: 0, proteinPer100g: 20, fatPer100g: 1)], editFood: "tuna", editQuantity: 1), store, profile)
        #expect(tuna.receipts.isEmpty && tuna.assistantText?.hasPrefix("I couldn't do that.") == true)
        #expect(try await meals(store).map(\.items) == before.map(\.items))
    }

    @Test func removingTheOnlyFoodAsksThenRemovesTheMeal() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Toast", 2, "slice", 43)]); defer { try? FileManager.default.removeItem(at: root) }
        let meal = try #require(try await meals(store).first)
        let asked = try await send("delete it", reply: CoachReply(target: .item(mealID: meal.id, itemID: meal.items[0].id), excerpt: "Toast"), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        #expect(asked.assistantText == "Remove the whole Toast meal?" && asked.receipts.isEmpty)
        #expect(try await meals(store).count == 1)
        let kept = try await send("Keep it", reply: CoachReply(target: .meal(mealID: meal.id), excerpt: "Toast"), store, profile)
        #expect(kept.assistantText == "OK" && kept.receipts.isEmpty)
        _ = try await send("delete it", reply: CoachReply(target: .item(mealID: meal.id, itemID: meal.items[0].id), excerpt: "Toast"), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        _ = try await send("Remove it", reply: CoachReply(target: .meal(mealID: meal.id), excerpt: "Toast"), store, profile)
        #expect(try await meals(store).isEmpty)
    }

    @Test func aTypedCorrectionChangesTheNamedFood() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Egg", 2, "egg", 140), Self.food("Toast", 2, "slice", 43)]); defer { try? FileManager.default.removeItem(at: root) }
        // The real model names the food only in `foods` here, which used to log a second toast.
        let toast = AppleInference.LocalTurn.Food(name: "toast", searchName: "toast", quantity: 1, unit: "slice", kcal: 100, carbs: 0, protein: 0, fat: 0, kcalPer100g: 0, carbsPer100g: 0, proteinPer100g: 0, fatPer100g: 0)
        _ = try await send("I only had one slice of toast, not two", reply: nil, turn: .init(intent: .edit, foods: [toast], editFood: nil, editQuantity: nil), fix: Fix(change: .share, number: 1, unit: "slice"), store, profile)
        var saved = try await meals(store)
        #expect(saved.count == 1 && saved[0].items.map(\.quantity) == [2, 1])
        _ = try await send("Delete the toast", reply: nil, turn: .init(intent: .edit, foods: [], editFood: "toast", editQuantity: 1), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        saved = try await meals(store)
        #expect(saved.count == 1 && saved[0].items.map(\.name) == ["Egg"])
    }

    @Test(arguments: ["the butter was 50 kcal", "delete the butter"])
    func aMessageAboutAnotherFoodNeverChangesTheTappedOne(_ text: String) async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Toast", 2, "slice", 43), Self.food("Butter", 1, "tablespoon", 104)]); defer { try? FileManager.default.removeItem(at: root) }
        let before = try await meals(store)
        let result = try await send("About the Toast from Tue 22 Dec: " + text, reply: CoachReply(target: .item(mealID: before[0].id, itemID: before[0].items[0].id), excerpt: "Toast"),
                                    fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        #expect(result.receipts.isEmpty && result.assistantText?.hasPrefix("I couldn't do that.") == true)
        #expect(try await meals(store).map(\.items) == before.map(\.items))
    }

    @Test func aTypedCorrectionThatFitsNoOneFoodChangesNothing() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Chicken salad", 1, "bowl", 300), Self.food("Chicken soup", 1, "bowl", 150), Self.food("Mac and cheese", 1, "bowl", 400)])
        defer { try? FileManager.default.removeItem(at: root) }
        let before = try await meals(store), remove = Fix(change: .remove, number: 0, unit: "")
        for (text, food) in [("delete the chicken", "chicken"), ("delete the banana and keep the rest", "banana")] {
            let result = try await send(text, reply: nil, turn: .init(intent: .edit, foods: [], editFood: food, editQuantity: nil), fix: remove, store, profile)
            #expect(result.receipts.isEmpty, "\(text)")
        }
        // The whole name still settles it.
        #expect(try await meals(store).map(\.items) == before.map(\.items))
        _ = try await send("delete the chicken soup", reply: nil, turn: .init(intent: .edit, foods: [], editFood: "chicken soup", editQuantity: nil), fix: remove, store, profile)
        #expect(try await meals(store)[0].items.map(\.name) == ["Chicken salad", "Mac and cheese"])
    }

    @Test func aCorrectionToAnEarlierMealNeverLogsOrTouchesAnother() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Toast", 2, "slice", 43)]); defer { try? FileManager.default.removeItem(at: root) }
        func food(_ name: String) -> AppleInference.LocalTurn.Food { .init(name: name, searchName: name, quantity: 1, unit: "slice", kcal: 100, carbs: 0, protein: 0, fat: 0, kcalPer100g: 0, carbsPer100g: 0, proteinPer100g: 0, fatPer100g: 0) }
        _ = try await send("banana", reply: nil, turn: .init(intent: .log, foods: [food("banana")], editFood: nil, editQuantity: nil), store, profile)
        let before = try await meals(store)
        #expect(before.count == 2)
        let typed = try await send("I only had one slice of toast, not two", reply: nil, turn: .init(intent: .edit, foods: [food("toast")], editFood: nil, editQuantity: nil), store, profile)
        #expect(typed.receipts.isEmpty)
        // A day is not a meal: today's banana is not what a reply to a day is about.
        let day = try await send("delete the banana", reply: CoachReply(target: .day(dayID: before[0].dayID), excerpt: "Tue 22 Dec"),
                                 turn: .init(intent: .edit, foods: [], editFood: "banana", editQuantity: nil), fix: Fix(change: .remove, number: 0, unit: ""), store, profile)
        #expect(day.receipts.isEmpty)
        #expect(try await meals(store).map(\.items) == before.map(\.items))
    }

    @Test func aQuestionGetsHowTodayStands() async throws {
        guard #available(iOS 27.0, *) else { Issue.record("Apple inference requires iOS 27"); return }
        let (store, profile, root) = try await setUp([Self.food("Toast", 2, "slice", 160)]); defer { try? FileManager.default.removeItem(at: root) }
        func ask() async throws -> CoachTurnResult { try await send("Calories left?", reply: nil, turn: .init(intent: .other, foods: [], editFood: nil, editQuantity: nil), store, profile) }
        let noTarget = try await ask()
        #expect(noTarget.assistantText == "Today: 160 kcal. Set a calorie target to see how much is left." && noTarget.receipts.isEmpty)
        let snapshot = try await store.snapshotForExport(), day = try #require(snapshot.days.first)
        _ = try await store.setGoals(GoalRecord(effectiveLocalDate: day.localDate, timeZoneID: day.timeZoneID, targets: NutritionValues(kcal: 1600), exerciseCreditEnabled: false), expectedRevision: nil, expectedProfileID: profile)
        #expect(try await ask().assistantText == "Today: 160 of 1,600 kcal, about 1,440 left.")
        try await store.deleteMeal(try #require(snapshot.meals.first).id, expectedProfileID: profile)
        #expect(try await ask().assistantText == "There's no food recorded for \(day.localDate) yet. Goal: 1,600 kcal a day.")
    }
}
