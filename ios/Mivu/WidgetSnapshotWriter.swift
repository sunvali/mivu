import Foundation
import WidgetKit

extension WidgetSnapshot {
    init(readModel: DiaryReadModel?, now: Date, cutoffHour: Int, usualMealMinutes: [Int]? = nil) {
        let zone = readModel?.activeDay?.timeZoneID ?? readModel?.head.profile.timeZoneID ?? TimeZone.current.identifier
        // From the day's start, so a day left open past the cutoff reads as over instead of lasting until tomorrow.
        let rolloverAt = Self.nextRollover(after: readModel?.activeDay?.startAt ?? now, timeZoneID: zone, cutoffHour: cutoffHour)
        guard let readModel else {
            self.init(day: "", eaten: 0, target: nil, hasDiary: false, rolloverAt: rolloverAt, writtenAt: now)
            return
        }
        let report = ProgressAnalytics.daily(readModel: readModel)
        self.init(day: report.localDate, eaten: report.foodTotals?.kcal ?? 0, target: report.creditedKcalTarget,
                  hasDiary: true, rolloverAt: rolloverAt, writtenAt: now,
                  lastLoggedAt: readModel.meals.filter(\.isSaved).map(\.capturedAt).max(), usualMealMinutes: usualMealMinutes)
    }

    /// Clock times the person usually eats at, for Pip's hungry mood: meals with a real time, grouped within 90 minutes;
    /// a group seen on three or more days gives its median, to the quarter hour. Night meals are left to Pip's sleep.
    static func usualMealMinutes(_ meals: [RecentMeal], calendar: Calendar) -> [Int] {
        let timed = meals.compactMap { meal in PipNotices.minutes(meal, calendar).map { (minute: $0, day: meal.localDate) } }
            .filter { (4 * 60..<22 * 60).contains($0.minute) }.sorted { $0.minute < $1.minute }
        var groups: [[(minute: Int, day: String)]] = []
        for meal in timed {
            if let first = groups.last?.first, meal.minute - first.minute <= 90 { groups[groups.count - 1].append(meal) } else { groups.append([meal]) }
        }
        return groups.filter { Set($0.map(\.day)).count >= 3 }.map { ($0[$0.count / 2].minute + 7) / 15 * 15 }
    }
}

/// Writes today's calories for the widgets and asks WidgetKit to redraw them.
@MainActor func publishWidgetSnapshot(_ readModel: DiaryReadModel?, usualMealMinutes: [Int]?) {
    guard let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: WidgetSnapshot.appGroup) else { return }
    let url = WidgetSnapshot.fileURL(in: container)
    #if DEBUG
    // Review hook: `--widget-snapshot-fixture '<snapshot json>'` pins the widgets to a synthetic day, so a mood can be
    // seen on a Home Screen without waiting for its hour (docs/verification/2026-12-11-pip-mood-widget.md).
    let arguments = ProcessInfo.processInfo.arguments
    if let index = arguments.firstIndex(of: "--widget-snapshot-fixture"), arguments.indices.contains(index + 1) {
        try? Data(arguments[index + 1].utf8).write(to: url, options: .atomic)
        return WidgetCenter.shared.reloadAllTimelines()
    }
    #endif
    // UI tests run synthetic diaries; they must never reach a real Home Screen widget.
    guard !DiaryLaunch.isUITest else { return }
    try? WidgetSnapshot(readModel: readModel, now: Date(), cutoffHour: DayCutoff.hour, usualMealMinutes: usualMealMinutes).write(to: url)
    WidgetCenter.shared.reloadAllTimelines()
}
