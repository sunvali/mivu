#if DEBUG
import Foundation

/// UI tests get three synthetic weeks with a usual breakfast that varies a little, and a pinned time of day.
enum UsualMealsUITestFixture {
    static var isEnabled: Bool { DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--usual-meals-fixture") }
    /// Today at `--usual-meals-clock HH:MM`.
    static var now: Date? {
        let arguments = ProcessInfo.processInfo.arguments
        guard isEnabled, let index = arguments.firstIndex(of: "--usual-meals-clock"), index + 1 < arguments.count else { return nil }
        let parts = arguments[index + 1].split(separator: ":").compactMap { Int($0) }
        return parts.count == 2 ? Calendar.current.date(bySettingHour: parts[0], minute: parts[1], second: 0, of: Date()) : nil
    }

    static func snapshot(now: Date = Date()) -> DiarySnapshot {
        let zone = TimeZone.current.identifier
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = .current
        let todayStart = calendar.startOfDay(for: now)
        func food(_ name: String, _ quantity: Double, _ unit: String, _ kcal: Double, _ protein: Double) -> FoodItem {
            FoodItem(name: name, quantity: quantity, unit: unit, nutrition: NutritionValues(kcal: kcal, carbs: kcal / 8, protein: protein, fat: kcal / 30),
                     provenance: .estimate, reference: "Synthetic \(name.lowercased())")
        }
        func breakfast(_ ago: Int) -> [FoodItem] {
            let usual = [food("Coffee with milk", 1, "cup", 30, 2), food("Cheese sandwich", 1, "piece", 380, 18)]
            switch ago {
            case 1: return usual + [food("Banana", 1, "medium", 105, 1)]
            case 3, 10: return [food("Pancakes", 3, "piece", 520, 11)]
            case 5: return [food("Sandwich with cheese", 1, "piece", 360, 17), food("Coffee", 1, "cup", 5, 0)]
            default: return usual
            }
        }
        let lunches = ["Chicken salad", "Tomato soup", "Tuna pasta", "Falafel plate", "Vegetable curry"]
        var days: [TrackingDay] = [], meals: [DiaryMeal] = []
        for ago in (0...20).reversed() {
            let start = calendar.date(byAdding: .day, value: -ago, to: todayStart)!
            let day = TrackingDay(localDate: diaryDateLabel(start, zone: zone), timeZoneID: zone, startAt: start, completeness: ago == 0 ? .unknown : .complete)
            days.append(day)
            guard ago > 0 else { continue }
            func add(_ hour: Int, _ minute: Int, _ items: [FoodItem]) {
                let at = calendar.date(bySettingHour: hour, minute: minute, second: 0, of: start)!
                meals.append(DiaryMeal(dayID: day.id, capturedAt: at, eatenAt: at, revision: 1, timePrecision: nil, items: items,
                                       submissions: [MealSubmission(baseRevision: 0, text: "Synthetic meal", photoIDs: [], reviewFirst: false, state: .saved)]))
            }
            add(8, ago % 4 * 7, breakfast(ago))
            add(13, 10, [food(lunches[ago % 5], 1, "plate", Double(380 + 70 * (ago % 5)), 25)])
            if ago % 2 == 0 { add(19, 30, [food("Grilled salmon", 150, "g", 310, 33), food("Rice", 1, "cup", 205, 4)]) }
        }
        let goal = GoalRecord(effectiveLocalDate: days[0].localDate, timeZoneID: zone, targets: NutritionValues(kcal: 1800, carbs: 200, protein: 100, fat: 60),
                              goalWeightKg: nil, exerciseCreditEnabled: false)
        return DiarySnapshot(revision: 1, profile: DiaryProfile(name: "Synthetic usual meals", timeZoneID: zone), days: days, meals: meals, goals: [goal],
                             activeDayID: days.last!.id, previousDayConfirmedAt: now)
    }
}
#endif
