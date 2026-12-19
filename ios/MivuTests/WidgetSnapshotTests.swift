import Foundation
import Testing
@testable import Mivu

@Suite struct WidgetSnapshotTests {
    let sample = WidgetSnapshot(day: "2026-10-20", eaten: 1359.6, target: 2000, hasDiary: true,
                                rolloverAt: Date(timeIntervalSince1970: 1_000), writtenAt: Date(timeIntervalSince1970: 0))

    @Test func roundTripsThroughFile() throws {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".json")
        try sample.write(to: url)
        #expect(WidgetSnapshot.read(from: url) == sample)
    }

    @Test func missingOrCorruptFileReadsNil() throws {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".json")
        #expect(WidgetSnapshot.read(from: url) == nil)
        try Data("{".utf8).write(to: url)
        #expect(WidgetSnapshot.read(from: url) == nil)
    }

    @Test func fileFromAnOlderAppStillDecodes() throws {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".json")
        try Data(#"{"day":"2026-10-20","eaten":1359.6,"target":2000,"hasDiary":true,"rolloverAt":-978306200,"writtenAt":-978307200}"#.utf8).write(to: url)
        #expect(WidgetSnapshot.read(from: url) == sample)
    }

    @Test func ringCapsWhenOverTargetAndIsEmptyWithoutTarget() {
        var snapshot = sample; snapshot.eaten = 2300
        #expect(snapshot.ringFraction == 1)
        snapshot.target = nil
        #expect(snapshot.ringFraction == 0)
    }

    @Test func afterRolloverKeepsTargetAndZeroesEaten() {
        var logged = sample; logged.lastLoggedAt = Date(timeIntervalSince1970: 500); logged.usualMealMinutes = [780]
        let next = logged.afterRollover()
        #expect(next.eaten == 0 && next.target == 2000 && next.hasDiary)
        #expect(next.lastLoggedAt == nil && next.usualMealMinutes == [780])
    }

    @Test func rolloverUsesTheDaysTimeZone() throws {
        // 23:00 UTC on the 20th is 02:00 on the 21st in Jerusalem; the next 4 AM there is 01:00 UTC on the 21st.
        let now = try #require(ISO8601DateFormatter().date(from: "2026-10-20T23:00:00Z"))
        let next = WidgetSnapshot.nextRollover(after: now, timeZoneID: "Asia/Jerusalem", cutoffHour: 4)
        #expect(next == ISO8601DateFormatter().date(from: "2026-10-21T01:00:00Z"))
    }
}

@Suite struct WidgetSnapshotWriterTests {
    @Test func noSelectedDiaryMeansSetUp() {
        let snapshot = WidgetSnapshot(readModel: nil, now: .now, cutoffHour: 4)
        #expect(!snapshot.hasDiary && snapshot.eaten == 0 && snapshot.target == nil)
    }

    @Test func snapshotMatchesTodaysReport() throws {
        let start = try #require(ISO8601DateFormatter().date(from: "2026-10-20T05:00:00Z"))
        let day = TrackingDay(localDate: "2026-10-20", timeZoneID: "Asia/Jerusalem", startAt: start)
        let meal = MealReadModel(id: UUID(), dayID: day.id, capturedAt: start, eatenAt: start, revision: 1, timePrecision: nil,
                                 items: [FoodItem(name: "Synthetic bowl", nutrition: NutritionValues(kcal: 1360))],
                                 submissions: [], photos: [], sourceTurnID: nil)
        let goal = GoalRecord(effectiveLocalDate: "2026-10-01", timeZoneID: "Asia/Jerusalem", targets: NutritionValues(kcal: 2000),
                              goalWeightKg: nil, exerciseCreditEnabled: false)
        let head = DiaryHead(profile: DiaryProfile(name: "Synthetic widget", timeZoneID: "Asia/Jerusalem"), revision: 1,
                             lineage: nil, activeDayID: day.id, previousDayConfirmedAt: nil, timelineGeneration: UUID())
        // Still being analyzed an hour later: not logged yet, so Pip has nothing to react to.
        var pending = meal; pending.id = UUID(); pending.revision = 0; pending.capturedAt = start.addingTimeInterval(3600)
        let model = DiaryReadModel(head: head, activeDay: day, meals: [meal, pending], weight: nil, workouts: [], activeGoal: goal, pendingAnalysisCount: 0)
        let snapshot = WidgetSnapshot(readModel: model, now: start, cutoffHour: 4, usualMealMinutes: [795])
        #expect(snapshot.lastLoggedAt == start && snapshot.usualMealMinutes == [795])
        let report = ProgressAnalytics.daily(readModel: model)
        #expect(snapshot.hasDiary && snapshot.day == "2026-10-20")
        #expect(snapshot.eaten == 1360 && snapshot.eaten == report.foodTotals?.kcal)
        #expect(snapshot.target == 2000)
        #expect(snapshot.rolloverAt == WidgetSnapshot.nextRollover(after: start, timeZoneID: "Asia/Jerusalem", cutoffHour: 4))
    }

    @Test func dayStillOpenAfterTheCutoffRollsOverImmediately() throws {
        // Yesterday's day started at 05:00 UTC; a write at 06:00 UTC today must not keep it until tomorrow's cutoff.
        let start = try #require(ISO8601DateFormatter().date(from: "2026-10-20T05:00:00Z"))
        let now = try #require(ISO8601DateFormatter().date(from: "2026-10-21T06:00:00Z"))
        let day = TrackingDay(localDate: "2026-10-20", timeZoneID: "UTC", startAt: start)
        let head = DiaryHead(profile: DiaryProfile(name: "Synthetic widget", timeZoneID: "UTC"), revision: 1,
                             lineage: nil, activeDayID: day.id, previousDayConfirmedAt: nil, timelineGeneration: UUID())
        let model = DiaryReadModel(head: head, activeDay: day, meals: [], weight: nil, workouts: [], activeGoal: nil, pendingAnalysisCount: 0)
        let snapshot = WidgetSnapshot(readModel: model, now: now, cutoffHour: 4)
        #expect(snapshot.rolloverAt <= now)
    }
}

@Suite struct UsualMealTimesTests {
    /// A synthetic meal eaten at a UTC clock time, `day` days into October 2026.
    static func meal(day: Int, _ hour: Int, _ minute: Int, timed: Bool = true) -> RecentMeal {
        let label = String(format: "2026-10-%02d", day)
        let eaten = ISO8601DateFormatter().date(from: String(format: "%@T%02d:%02d:00Z", label, hour, minute))!
        return RecentMeal(localDate: label, meal: MealReadModel(
            id: UUID(), dayID: UUID(), capturedAt: eaten.addingTimeInterval(timed ? 0 : 30_000), eatenAt: eaten, revision: 1,
            timePrecision: timed ? .exact : nil, timeZoneID: "UTC", items: [], submissions: [], photos: [], sourceTurnID: nil))
    }
    func usual(_ meals: [RecentMeal]) -> [Int] {
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: "UTC")!
        return WidgetSnapshot.usualMealMinutes(meals, calendar: calendar)
    }

    @Test func aMealTimeSeenOnThreeDaysIsUsualToTheQuarterHour() {
        let lunches = [Self.meal(day: 13, 12, 40), Self.meal(day: 14, 13, 10), Self.meal(day: 15, 13, 20)]
        #expect(usual(lunches) == [13 * 60 + 15])
        // Two breakfasts are not a habit yet, and two lunches on one day count once.
        #expect(usual(lunches + [Self.meal(day: 13, 8, 0), Self.meal(day: 14, 8, 10)]) == [13 * 60 + 15])
        #expect(usual([Self.meal(day: 13, 12, 40), Self.meal(day: 13, 13, 10), Self.meal(day: 15, 13, 20)]).isEmpty)
    }

    @Test func separateMealsGiveSeparateTimes() {
        let days = [13, 14, 15]
        #expect(usual(days.map { Self.meal(day: $0, 8, 0) } + days.map { Self.meal(day: $0, 19, 30) }) == [8 * 60, 19 * 60 + 30])
    }

    @Test func nightMealsAndGuessedTimesDoNotCount() {
        #expect(usual([13, 14, 15].map { Self.meal(day: $0, 23, 0) }).isEmpty)
        #expect(usual([13, 14, 15].map { Self.meal(day: $0, 13, 0, timed: false) }).isEmpty)
    }
}

@Suite struct TodayTotalsTests {
    @Test func pendingMealKeepsTheTotalUnknown() throws {
        let start = try #require(ISO8601DateFormatter().date(from: "2026-10-20T05:00:00Z"))
        let day = TrackingDay(localDate: "2026-10-20", timeZoneID: "UTC", startAt: start)
        let head = DiaryHead(profile: DiaryProfile(name: "Synthetic today", timeZoneID: "UTC"), revision: 1,
                             lineage: nil, activeDayID: day.id, previousDayConfirmedAt: nil, timelineGeneration: UUID())
        let pending = MealReadModel(id: UUID(), dayID: day.id, capturedAt: start, eatenAt: start, revision: 0, timePrecision: nil,
                                    items: [], submissions: [], photos: [], sourceTurnID: nil)
        let waiting = DiaryReadModel(head: head, activeDay: day, meals: [pending], weight: nil, workouts: [], activeGoal: nil, pendingAnalysisCount: 1)
        #expect(waiting.todayTotals.kcal == nil, "a pending meal is not 0 kcal")
        let empty = DiaryReadModel(head: head, activeDay: day, meals: [], weight: nil, workouts: [], activeGoal: nil, pendingAnalysisCount: 0)
        #expect(empty.todayTotals.kcal == 0, "nothing logged reads 0")
        let elsewhere = DiaryReadModel(head: head, activeDay: day, meals: [], weight: nil, workouts: [], activeGoal: nil, pendingAnalysisCount: 1)
        #expect(elsewhere.todayTotals.kcal == 0, "work pending on another day does not blank today")
    }
}
