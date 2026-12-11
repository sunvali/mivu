import Foundation

/// Pip's mood on the widgets. Pure, so every rule is pinned by tests and the widget only draws the answer.
/// Kind only: no mood blames, and over the target Pip is simply content.
enum PipMood: Equatable, Sendable {
    case hello, hungry, yum, proud, goodNight, content

    /// Lunch and dinner, until the diary shows the person's own meal times.
    static let defaultMealMinutes = [13 * 60, 19 * 60]

    /// The first rule that matches, on the phone's own clock. `snapshot` is already rolled over for `now`.
    static func choose(_ snapshot: WidgetSnapshot?, at now: Date, zone: TimeZone = .current) -> PipMood {
        guard let snapshot, snapshot.hasDiary else { return .hello }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let clock = calendar.dateComponents([.hour, .minute], from: now)
        let minute = (clock.hour ?? 0) * 60 + (clock.minute ?? 0)
        // On today's clock, so a meal logged yesterday evening reads as negative.
        // shortcut: elapsed minutes stand in for the wall clock, an hour off on a daylight-saving day; read the clock of `lastLoggedAt` if hungry misfires then.
        // A time more than two days away is a damaged file, not a meal, and would not fit the conversion below.
        let loggedMinute = snapshot.lastLoggedAt.map { now.timeIntervalSince($0) / 60 }.flatMap { abs($0) < 2880 ? minute - Int($0) : nil }
        if let loggedMinute, (minute - 59...minute).contains(loggedMinute) { return .yum }
        if minute >= 22 * 60 || minute < 4 * 60 { return .goodNight }
        if let target = snapshot.target, target > 0, snapshot.eaten >= target * 0.9 {
            return snapshot.eaten <= target * 1.1 ? .proud : .content
        }
        let mealTime = (snapshot.usualMealMinutes ?? defaultMealMinutes).contains { meal in
            (meal - 30..<meal + 90).contains(minute) && (loggedMinute ?? .min) < meal - 90
        }
        if mealTime { return .hungry }
        return loggedMinute == nil && minute < 11 * 60 ? .hello : .content
    }

    /// One state of the widgets: the snapshot as it stands at `date` and Pip's mood then.
    struct Moment: Equatable, Sendable {
        var date: Date
        var snapshot: WidgetSnapshot?
        var mood: PipMood
    }

    /// Pip's next 24 hours: now, then each moment at which his mood or the day changes, so he lives while the app is closed.
    static func timeline(_ stored: WidgetSnapshot?, from now: Date, zone: TimeZone = .current) -> [Moment] {
        func moment(_ date: Date) -> Moment {
            let snapshot = stored.map { date >= $0.rolloverAt ? $0.afterRollover() : $0 }
            return Moment(date: date, snapshot: snapshot, mood: choose(snapshot, at: date, zone: zone))
        }
        var moments = [moment(now)]
        let start = now.timeIntervalSinceReferenceDate, quarter = 900.0
        var ticks = Array(stride(from: (start / quarter).rounded(.down) * quarter + quarter, through: start + 86_400, by: quarter))
        // Yum ends an hour after the meal was logged, which is rarely on a quarter hour. The next whole second, so the hour has surely passed.
        if let yumEnds = stored?.lastLoggedAt?.timeIntervalSinceReferenceDate.advanced(by: 3600).rounded(.up), yumEnds > start { ticks.append(yumEnds) }
        for tick in ticks.sorted() {
            let next = moment(Date(timeIntervalSinceReferenceDate: tick))
            if next.mood != moments.last?.mood || next.snapshot != moments.last?.snapshot { moments.append(next) }
        }
        return moments
    }
}
