import Foundation
import Testing
@testable import Mivu

@Suite @MainActor struct UsualMealLoggingTests {
    private func opened(_ name: String = #function) async throws -> (DiaryViewModel, UsualMeal, Date, URL) {
        let root = URL.temporaryDirectory.appending(path: "Usual-" + UUID().uuidString)
        let now = Calendar.current.date(bySettingHour: 8, minute: 10, second: 0, of: Date())!
        let store = DiaryStore(directory: root)
        _ = try await store.importProfile(UsualMealsUITestFixture.snapshot())
        let model = DiaryViewModel(store: store)
        await model.load(createDefaultProfile: false)
        if model.readModel == nil, let id = model.profiles.first?.id { await model.switchProfile(id) }
        await model.loadRecentMeals()
        return (model, try #require(model.usualMeal(at: now)), now, root)
    }

    @Test func oneTapLogsTheUsualFoodsWithAFinishedExchangeAndUndo() async throws {
        let (model, usual, now, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        let owner = try #require(model.readModel?.profile.id)
        #expect(usual.kcal == 410 && usual.title == "Usual breakfast")
        let receipt = try #require(await model.logUsualMeal(usual, at: now))

        let meal = try #require(model.todaysMeals.first)
        #expect(model.todaysMeals.count == 1 && meal.eatenAt == now && meal.totals.kcal == 410)
        func amounts(_ items: [FoodItem]) -> [String] { items.map { "\($0.name) \($0.quantity) \($0.unit) \($0.nutrition.protein ?? -1) \($0.provenance)" } }
        #expect(amounts(meal.items) == amounts(usual.meal.items))
        #expect(Set(meal.items.map(\.id)).isDisjoint(with: usual.meal.items.map(\.id)))
        let turn = try await model.store.coachResult(turnID: receipt.turnID, expectedProfileID: owner)
        #expect(turn.state == .completed && turn.text == "Usual breakfast" && turn.receipts.count == 1 && turn.assistantText == "Saved — about **410** kcal.")

        // The same tap again, and the same meal offered in Coach, find nothing left to log.
        #expect(model.usualMeal(at: now) == nil)
        #expect(await model.logUsualMeal(usual, at: now) == nil)
        #expect(model.todaysMeals.count == 1)

        #expect(await model.change { try await model.store.undoCoachChange(operationKey: receipt.operationKey, expectedProfileID: owner) })
        #expect(model.todaysMeals.isEmpty)
        #expect(model.usualMeal(at: now) != nil)
    }

    @Test func twoTapsAtOnceLogOneMeal() async throws {
        let (model, usual, now, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        async let first = model.logUsualMeal(usual, at: now)
        async let second = model.logUsualMeal(usual, at: now)
        let receipts = await [first, second].compactMap { $0 }
        #expect(receipts.count == 1 && model.todaysMeals.count == 1)
    }

    /// The app stayed open past the cutoff: yesterday is still the open day when breakfast is tapped.
    @Test func aTapOnANewMorningStartsThatDay() async throws {
        let (model, usual, now, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        let yesterday = try #require(model.activeDay), tomorrow = try #require(Calendar.current.date(byAdding: .day, value: 1, to: now))
        _ = try #require(await model.logUsualMeal(usual, at: tomorrow), "\(model.errorMessage ?? "")")
        #expect(model.activeDay?.localDate == diaryDateLabel(tomorrow, zone: yesterday.timeZoneID))
        #expect(model.todaysMeals.map(\.totals.kcal) == [410])
    }

    @Test func itNeverLandsOnAPhotoPipIsAskingAbout() async throws {
        let (model, usual, now, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        let token = try #require(model.selection), owner = token.identity.profileID, day = try #require(model.activeDay)
        let photo = MealPhoto(data: Data([255, 216, 255, 0]), createdAt: now, role: .unspecified)
        let asking = UUID()
        _ = try await model.store.captureProjection(text: "", photos: [photo], reviewFirst: false, dayID: day.id, at: now.addingTimeInterval(-6 * 3600), dateOnly: false,
                                                    submissionID: asking, forCoach: true, expectedSelection: token, expectedProfileID: owner)
        try await model.store.completeCoachTurn(turnID: asking, assistantText: "What is this?", question: CoachQuestion(kind: .food, candidates: [], originalText: ""), expectedProfileID: owner)
        try await model.refresh(profileID: owner)
        _ = try #require(await model.logUsualMeal(usual, at: now))
        #expect(model.todaysMeals.count == 2)
        #expect(model.todaysMeals.contains { $0.totals.kcal == 410 && $0.photos.isEmpty })
    }

    @Test func hidingAnOfferLastsOneDayEvenBeforeTheDayStarts() async throws {
        let (model, usual, _, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        let day = try #require(model.activeDay)
        var snack = usual; snack.minute = 16 * 60 + 30
        #expect(model.hiddenKey(usual).contains(day.localDate) && model.hiddenKey(usual) != model.hiddenKey(snack))
    }

    @Test func coachIsToldWhichMealIsUsual() async throws {
        let (model, usual, _, root) = try await opened(); defer { try? FileManager.default.removeItem(at: root) }
        let note = try UsualMeals.instruction(model.usualMeals)
        #expect(note.contains(usual.meal.id.uuidString) && note.contains("\"meal\":\"breakfast\"") && note.contains("copy_meal"))
        #expect(try UsualMeals.instruction([]).isEmpty)
    }
}
