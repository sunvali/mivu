#if DEBUG
import Foundation

/// Today with one saved breakfast under a portions goal of 5 protein, 6 carb and 3 fat: eggs (protein), toast (carb) and a free salad.
enum PortionsUITestFixture {
    static var isEnabled: Bool { DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--portions-fixture") }
    static func snapshot(now: Date = Date()) -> DiarySnapshot {
        let zone = TimeZone.current.identifier
        let day = TrackingDay(localDate: diaryDateLabel(now, zone: zone), timeZoneID: zone, startAt: now, completeness: .unknown)
        func food(_ name: String, _ quantity: Double, _ unit: String, _ nutrition: NutritionValues, _ groups: [String]) -> FoodItem {
            var item = FoodItem(name: name, quantity: quantity, unit: unit, nutrition: nutrition, provenance: .estimate, reference: "Synthetic", uncertain: false, nutrientSources: [:])
            item.groups = groups
            return item
        }
        let meal = DiaryMeal(dayID: day.id, capturedAt: now, eatenAt: now, revision: 1, timePrecision: .dateOnly, items: [
            food("Synthetic eggs", 2, "piece", NutritionValues(kcal: 143, carbs: 1, protein: 13, fat: 10), ["protein"]),
            food("Synthetic toast", 1, "slice", NutritionValues(kcal: 80, carbs: 15, protein: 3, fat: 1), ["carb"]),
            food("Synthetic salad", 1, "bowl", NutritionValues(kcal: 40, carbs: 8, protein: 1, fat: 0), [])
        ])
        var goal = GoalRecord(effectiveLocalDate: "2026-01-01", timeZoneID: zone, targets: NutritionValues(kcal: 1_800, carbs: 90, protein: 65, fat: 15), goalWeightKg: nil, exerciseCreditEnabled: false)
        goal.plan = TrackingPlan(kind: "portions", budget: PortionValues(carb: 6, protein: 5, fat: 3))
        return DiarySnapshot(revision: 1, profile: DiaryProfile(name: "Synthetic portions", timeZoneID: zone),
                             days: [day], meals: [meal], goals: [goal], activeDayID: day.id, previousDayConfirmedAt: now)
    }
}
#endif
