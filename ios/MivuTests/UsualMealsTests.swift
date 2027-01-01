import Foundation
import Testing
@testable import Mivu

struct UsualMealsTests {
    private var calendar: Calendar { var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!; return c }
    private typealias Food = (name: String, quantity: Double, unit: String, kcal: Double?)
    private let coffee: Food = ("Coffee with milk", 1, "cup", 30), sandwich: Food = ("Cheese sandwich", 1, "piece", 380), eggs: Food = ("Eggs", 3, "piece", 230)
    /// `ago` days before 2026-11-22.
    private func meal(_ ago: Int, _ hour: Int, _ minute: Int = 0, _ foods: [Food], revision: Int = 1, precision: MealTimePrecision? = nil) -> RecentMeal {
        let at = calendar.date(from: DateComponents(year: 2026, month: 11, day: 22 - ago, hour: hour, minute: minute))!
        let items = foods.map { FoodItem(name: $0.name, quantity: $0.quantity, unit: $0.unit, nutrition: NutritionValues(kcal: $0.kcal)) }
        return RecentMeal(localDate: diaryDateLabel(at, zone: "UTC"), meal: MealReadModel(id: UUID(), dayID: UUID(), capturedAt: at, eatenAt: at, revision: revision,
            timePrecision: precision, items: items, submissions: [], photos: [], sourceTurnID: nil))
    }
    private func find(_ recent: [RecentMeal]) -> [UsualMeal] { UsualMeals.find(recent.sorted { $0.meal.eatenAt > $1.meal.eatenAt }, calendar: calendar) }
    private func offer(_ usuals: [UsualMeal], _ hour: Int, _ minute: Int = 0, today: [RecentMeal] = []) -> UsualMeal? {
        UsualMeals.offer(usuals, minute: hour * 60 + minute, todaysMeals: today.map(\.meal), calendar: calendar)
    }

    @Test func threeMorningsMakeAUsualBreakfastAndTwoDoNot() throws {
        let days = [1, 3, 5].map { meal($0, 8, $0, [coffee, sandwich]) }
        let usual = try #require(find(days).first)
        #expect(usual.slot == .breakfast && usual.kcal == 410 && usual.minute == 483 && usual.title == "Usual breakfast")
        #expect(find(Array(days.prefix(2))).isEmpty)
        // Three logs on one morning are one day.
        #expect(find((0..<3).map { meal(1, 8, $0, [coffee, sandwich]) }).isEmpty)
    }

    @Test func smallDifferencesDoNotHideIt() throws {
        let banana: Food = ("Banana", 1, "medium", 105)
        let recent = [meal(1, 8, 0, [coffee, sandwich, banana]), meal(2, 8, 30, [("Sandwich with cheese", 1, "piece", 400), ("coffee with oat milk", 1, "cup", 35)]),
                      meal(3, 7, 45, [sandwich]), meal(4, 8, 0, [coffee, sandwich]), meal(6, 8, 10, [coffee, sandwich])]
        let usual = try #require(find(recent).first)
        // The version eaten most often is the one offered, not yesterday's with the banana.
        #expect(usual.meal.items.map(\.name) == ["Coffee with milk", "Cheese sandwich"] && usual.kcal == 410)
    }

    @Test func aSharedCoffeeIsNotASharedBreakfast() {
        #expect(find([meal(1, 8, 0, [coffee, sandwich]), meal(2, 8, 0, [coffee, eggs]), meal(3, 8, 0, [coffee, ("Pancakes", 3, "piece", 520)])]).isEmpty)
    }

    @Test func anExactTieTakesTheNewestVersion() throws {
        let usual = try #require(find([meal(1, 8, 0, [("Bread", 3, "slice", 240)]), meal(2, 8, 0, [("Bread", 2, "slices", 160)]), meal(3, 8, 0, [("Bread", 1, "slice", 80)])]).first)
        #expect(usual.meal.items[0].quantity == 3)
    }

    @Test func aHabitThatStoppedGivesWayToTheNewOne() throws {
        let old = (8...19).map { meal($0, 8, 0, [coffee, sandwich]) }, new = (1...7).map { meal($0, 8, 0, [eggs]) }
        #expect(find(old + new).map(\.kcal) == [230])
    }

    @Test func aRareMealAmongManyMorningsIsNotUsual() {
        let varied = (1...15).map { day in meal(day, 8, 0, [day % 5 == 0 ? eggs : ("Dish\(day)", 1, "plate", Double(100 * day))]) }
        #expect(find(varied).isEmpty)
    }

    @Test func mealsWithoutATimeOrCaloriesAreLeftOut() {
        #expect(find((1...5).map { meal($0, 0, 0, [eggs], precision: .dateOnly) }).isEmpty)
        #expect(find((1...5).map { meal($0, 8, 0, [("Eggs", 3, "piece", nil)]) }).isEmpty)
        #expect(find((1...5).map { meal($0, 8, 0, [eggs], revision: 0) }).isEmpty)
    }

    @Test func itIsOfferedAroundItsTimeOnly() {
        let usuals = find((1...5).map { meal($0, 8, 0, [coffee, sandwich]) })
        #expect(offer(usuals, 6, 20) == nil)
        #expect(offer(usuals, 6, 40) != nil && offer(usuals, 8) != nil && offer(usuals, 10, 50) != nil)
        #expect(offer(usuals, 11, 10) == nil && offer(usuals, 20) == nil)
    }

    @Test func anythingEatenForThatMealEndsTheOffer() {
        let usuals = find((1...5).map { meal($0, 8, 0, [coffee, sandwich]) })
        #expect(offer(usuals, 9, today: [meal(0, 8, 30, [coffee, sandwich])]) == nil)
        #expect(offer(usuals, 9, today: [meal(0, 7, 0, [eggs])]) == nil)
        // Still being worked out, so it may well be breakfast.
        #expect(offer(usuals, 9, today: [meal(0, 8, 55, [], revision: 0)]) == nil)
        // An early coffee is not breakfast, and last night's late snack is not this morning.
        #expect(offer(usuals, 9, today: [meal(0, 7, 30, [coffee])]) != nil)
        #expect(offer(usuals, 9, today: [meal(0, 1, 0, [eggs])]) != nil)
    }

    @Test func theNearestOfTwoUsualsIsOffered() {
        let snack: Food = ("Yogurt", 1, "cup", 150), dinner: Food = ("Chicken and rice", 1, "plate", 640)
        let usuals = find((1...5).flatMap { [meal($0, 16, 30, [snack]), meal($0, 19, 0, [dinner])] })
        #expect(offer(usuals, 16, 45)?.title == "Usual snack")
        #expect(offer(usuals, 18, 30)?.title == "Usual dinner")
        #expect(offer(usuals, 18, 0, today: [meal(0, 16, 30, [snack])])?.title == "Usual dinner")
    }
}
