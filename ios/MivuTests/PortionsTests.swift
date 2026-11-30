import Foundation
import Testing
@testable import Mivu

@Suite struct PortionsTests {
    private let sizes = TrackingPlan.defaultSizes
    private func food(carbs: Double? = 1, protein: Double? = 13, fat: Double? = 10, groups: [String]? = nil) -> FoodItem {
        var item = FoodItem(name: "Synthetic eggs", quantity: 2, unit: "piece", nutrition: NutritionValues(kcal: 143, carbs: carbs, protein: protein, fat: fat))
        item.groups = groups
        return item
    }
    private func goal(_ plan: TrackingPlan? = nil) -> GoalRecord {
        var goal = GoalRecord(effectiveLocalDate: "2026-11-30", timeZoneID: "Asia/Jerusalem", targets: NutritionValues(kcal: 1800), goalWeightKg: nil, exerciseCreditEnabled: false)
        goal.plan = plan
        return goal
    }

    // MARK: Calculation

    @Test func groupedFoodCountsOnlyInItsGroups() {
        #expect(Portions.used([food(groups: ["protein"])], sizes: sizes) == PortionValues(carb: 0, protein: 1, fat: 0))
    }

    @Test func foodWithoutGroupsCountsFromItsGrams() {
        #expect(Portions.used([food()], sizes: sizes) == PortionValues(carb: 1.0 / 15, protein: 1, fat: 2))
    }

    @Test func freeFoodCountsNothing() {
        #expect(Portions.used([food(groups: [])], sizes: sizes) == PortionValues(carb: 0, protein: 0, fat: 0))
    }

    @Test func unknownGroupAndUnknownNutrientCountNothing() {
        #expect(Portions.used([food(carbs: 30, groups: ["carb", "dairy"])], sizes: sizes) == PortionValues(carb: 2, protein: 0, fat: 0))
        #expect(Portions.used([food(carbs: nil, groups: ["carb"])], sizes: sizes).carb == 0)
    }

    @Test func missingSizeCountsNothingInsteadOfDividingByZero() {
        #expect(Portions.used([food(groups: ["protein"])], sizes: PortionValues(carb: 15, protein: nil, fat: 5)).protein == 0)
    }

    @Test func aSmallerSizeMakesMorePortions() {
        let used = Portions.used([food(groups: ["protein"])], sizes: PortionValues(carb: 15, protein: 7, fat: 5))
        #expect(Portions.shown(used.protein ?? 0) == "2")
    }

    @Test func portionsShowToTheNearestHalf() {
        #expect(Portions.shown(0.24) == "0")
        #expect(Portions.shown(0.25) == "½")
        #expect(Portions.shown(1.5) == "1½")
        #expect(Portions.shown(3) == "3")
    }

    @Test func totalsAddBeforeRounding() {
        let small = food(carbs: 4.5, groups: ["carb"])
        var other = small; other.id = UUID()
        #expect(Portions.shown(Portions.used([small], sizes: sizes).carb ?? 0) == "½")
        #expect(Portions.shown(Portions.used([small, other], sizes: sizes).carb ?? 0) == "½")
    }

    @Test func lineNamesEachGroupThatShows() {
        #expect(Portions.line(PortionValues(carb: 1, protein: 2, fat: 0.5)) == "2 protein · 1 carb · ½ fat")
        #expect(Portions.line(PortionValues(carb: 0.1, protein: 0, fat: 0)) == nil)
    }

    // MARK: Plan

    @Test func suggestedBudgetDividesTargetsBySizes() {
        #expect(TrackingPlan.suggestedBudget(NutritionValues(carbs: 90, protein: 65, fat: 15), sizes: sizes) == PortionValues(carb: 6, protein: 5, fat: 3))
        #expect(TrackingPlan.suggestedBudget(NutritionValues(carbs: 100), sizes: sizes) == PortionValues(carb: 6.5, protein: nil, fat: nil))
    }

    @Test func turningOnKeepsAnEarlierBudgetAndFillsAnEmptyOne() {
        var earlier = TrackingPlan(kind: "calories", budget: PortionValues(carb: 4, protein: 4, fat: 2))
        earlier.turnOn(targets: NutritionValues(carbs: 90, protein: 65, fat: 15))
        #expect(earlier.isPortions)
        #expect(earlier.budget == PortionValues(carb: 4, protein: 4, fat: 2))
        var fresh = TrackingPlan(kind: "calories")
        fresh.turnOn(targets: NutritionValues(carbs: 90, protein: 65, fat: 15))
        #expect(fresh.budget == PortionValues(carb: 6, protein: 5, fat: 3))
        #expect(fresh.sizes == TrackingPlan.defaultSizes)
    }

    // MARK: Stored data

    @Test func goalAndFoodSavedBeforePortionsStillDecode() throws {
        let oldGoal = #"{"id":"00000000-0000-0000-0000-000000000001","effectiveLocalDate":"2026-11-30","timeZoneID":"Asia/Jerusalem","revision":1,"targets":{"kcal":1800},"exerciseCreditEnabled":false}"#
        #expect(try JSONDecoder().decode(GoalRecord.self, from: Data(oldGoal.utf8)).plan == nil)
        let oldFood = #"{"id":"00000000-0000-0000-0000-000000000001","name":"Synthetic bread","quantity":2,"unit":"slice","nutrition":{"kcal":160},"provenance":"estimate","reference":"r","uncertain":true,"nutrientSources":{}}"#
        #expect(try JSONDecoder().decode(FoodItem.self, from: Data(oldFood.utf8)).groups == nil)
    }

    @Test func planFromANewerBuildLoadsAsCalories() throws {
        let newer = #"{"kind":"points","budget":{},"sizes":{"carb":15,"protein":13,"fat":5}}"#
        let plan = try JSONDecoder().decode(TrackingPlan.self, from: Data(newer.utf8))
        #expect(plan.kind == "points")
        #expect(!plan.isPortions)
        #expect(throws: Never.self) { try validateGoalFields(goal(plan)) }
    }

    @Test func goalWithoutAPlanEncodesNoKey() throws {
        #expect(!String(decoding: try JSONEncoder().encode(goal()), as: UTF8.self).contains("plan"))
    }

    @Test func invalidPlansAndGroupsAreRejected() {
        func plan(_ change: (inout TrackingPlan) -> Void) -> GoalRecord { var plan = TrackingPlan(kind: "portions"); change(&plan); return goal(plan) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.protein = 0 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.carb = 1001 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.fat = nil }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.budget.carb = -1 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.budget.fat = 101 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.kind = "" }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.kind = String(repeating: "k", count: 41) }) }
        #expect(throws: Never.self) { try validateGoalFields(plan { $0.budget = PortionValues(carb: 6, protein: 5, fat: 3) }) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food(groups: Array(repeating: "carb", count: 9))]) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food(groups: [""])]) }
        #expect(throws: Never.self) { try validateItems([food(groups: ["carb", "dairy"])]) }
    }
}
