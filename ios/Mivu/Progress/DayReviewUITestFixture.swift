#if DEBUG
import Foundation

/// UI tests seed two logged weeks with a gap: three half-logged days and seven with nothing, relative to the real clock.
enum DayReviewUITestFixture {
    static var isEnabled: Bool { DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--missed-days-fixture") }

    static func snapshot(now: Date = Date()) -> DiarySnapshot {
        let zone = TimeZone.current.identifier, today = wakingDateLabel(now, zone: zone)
        var snapshot = DiarySnapshot(revision: 1, profile: DiaryProfile(name: "Synthetic missed days", timeZoneID: zone), previousDayConfirmedAt: now)
        func day(_ offset: Int) -> TrackingDay {
            let date = DiaryReport.shift(today, by: -offset), noon = (try? diaryDateOnlyInstant(date, zone: zone)) ?? now
            let day = TrackingDay(localDate: date, timeZoneID: zone, startAt: offset == 0 ? now : noon)
            snapshot.days.append(day); return day
        }
        func meal(_ day: TrackingDay, _ name: String, _ kcal: Double) {
            let food = FoodItem(name: name, quantity: 1, unit: "serving", nutrition: NutritionValues(kcal: kcal, carbs: kcal / 8, protein: kcal / 20, fat: kcal / 30), provenance: .estimate, reference: "Synthetic")
            snapshot.meals.append(DiaryMeal(dayID: day.id, capturedAt: day.startAt, eatenAt: day.startAt, revision: 1, items: [food]))
        }
        for offset in (2...24).reversed() {
            switch offset {
            case 13: meal(day(offset), "Shakshuka", 310)
            case 6: meal(day(offset), "Iced coffee", 150)
            case 5: let coffee = day(offset); meal(coffee, "Iced coffee", 150); meal(coffee, "Toast", 270)
            case 7...12, 4: break
            default: let full = day(offset); meal(full, "Shakshuka", 520); meal(full, "Chicken and rice", 780); meal(full, "Pasta", 560 + Double(offset % 4) * 60)
            }
        }
        snapshot.goals = [GoalRecord(effectiveLocalDate: DiaryReport.shift(today, by: -24), timeZoneID: zone, targets: NutritionValues(kcal: 2_000, carbs: 220, protein: 130, fat: 65), goalWeightKg: nil, exerciseCreditEnabled: false)]
        let yesterday = day(1); meal(yesterday, "Chicken and rice", 780); meal(yesterday, "Pasta", 1_020)
        snapshot.activeDayID = day(0).id
        return snapshot
    }
}
#endif
