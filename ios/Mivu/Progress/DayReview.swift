import Foundation

/// Days that look missed or only half logged, as one Coach reply lists them. The app finds and counts them; the model never judges a day.
struct DayReview: Codable, Equatable, Sendable {
    struct Day: Codable, Equatable, Sendable, Identifiable {
        var localDate: String
        var mealCount: Int
        /// Nil without food, or when a food's calories are unknown.
        var kcal: Double? = nil
        /// True when the person had counted the day by hand, or food on it was still being read.
        var counted: Bool? = nil
        var pending: Bool? = nil
        var id: String { localDate }
    }
    /// What a skip changed, kept so Undo restores exactly that.
    struct Outcome: Codable, Equatable, Sendable {
        var skipped: [String] = []
        /// Days the person unticked; with food they are remembered as real.
        var kept: [String] = []
        /// Earlier completeness per day row, where it was not `unknown`.
        var before: [String: DayCompleteness] = [:]
        /// Day rows the skip added for dates that had none; Undo removes them again.
        var added: [String] = []
        /// The average of the last 30 days, when this changed it.
        var averageBefore: Double? = nil
        var averageAfter: Double? = nil
    }
    /// The dates that were checked, inclusive.
    var from: String
    var to: String
    /// Oldest first.
    var days: [Day]
    /// Nil while the list waits for the person, and again after Undo.
    var outcome: Outcome? = nil
    var undone: Bool? = nil

    static let maximumDays = 366

    /// What a stored or restored turn may hold: a card stays bounded however it arrived.
    static func isValid(_ review: DayReview) -> Bool {
        let dates = Set(review.days.map(\.localDate)), touched = (review.outcome?.skipped ?? []) + (review.outcome?.kept ?? [])
        return (1...maximumDays).contains(review.days.count) && dates.count == review.days.count
            && ([review.from, review.to] + dates).allSatisfy(validLocalDate)
            && review.days.allSatisfy { $0.mealCount >= 0 && $0.kcal?.isFinite != false }
            && Set(touched).count == touched.count && dates.isSuperset(of: touched) && (review.outcome?.before.count ?? 0) <= 2 * maximumDays
            && (review.outcome?.added.count ?? 0) <= maximumDays
    }

    /// Consecutive dates as first and last, oldest first.
    static func runs(_ dates: [String]) -> [(first: String, last: String)] {
        dates.sorted().reduce(into: []) { runs, date in
            if let last = runs.last?.last, DiaryReport.shift(last, by: 1) == date { runs[runs.count - 1].last = date } else { runs.append((date, date)) }
        }
    }
    static func modelDates(_ dates: [String]) -> [String] { runs(dates).map { $0.first == $0.last ? $0.first : "\($0.first) to \($0.last)" } }

    // MARK: For the model

    static func operationKey(_ turnID: UUID) -> String { "\(turnID.uuidString)/skip_days" }
    /// The turn whose skip this key names; the model may send the turn's key or one write's longer key.
    static func turnID(operationKey key: String) -> UUID? {
        let parts = key.split(separator: "/", maxSplits: 2)
        return parts.count > 1 && parts[1] == "skip_days" ? UUID(uuidString: String(parts[0])) : nil
    }

    /// The tool result of `review_days`. Numbers Pip repeats in prose are grounded by it.
    func output() throws -> String {
        struct Output: Encodable {
            struct Logged: Encodable { var date: String; var meals: Int; var kcal: Double? }
            var saved = false
            var shown: Bool, checked_from: String, checked_to: String, count: Int
            var first_date: String?, little_logged: [Logged], nothing_logged_count: Int, nothing_logged: [String]
        }
        let empty = days.filter { $0.mealCount == 0 }.map(\.localDate), logged = days.filter { $0.mealCount > 0 }
        return try coachJSON(Output(shown: !days.isEmpty, checked_from: from, checked_to: to, count: days.count, first_date: days.first?.localDate,
            little_logged: logged.prefix(60).map { .init(date: $0.localDate, meals: $0.mealCount, kcal: $0.kcal?.rounded()) },
            nothing_logged_count: empty.count, nothing_logged: Self.modelDates(empty)))
    }
    /// How a later message reads this card, so "undo that" finds its key.
    func line(_ turnID: UUID) -> String {
        guard let outcome else {
            return "[days to skip shown, \(undone == true ? "undone, all count again" : "nothing skipped yet"): \(Self.modelDates(days.map(\.localDate)).joined(separator: ", "))]"
        }
        let kept = outcome.kept.isEmpty ? "" : "; kept as real: " + Self.modelDates(outcome.kept).joined(separator: ", ")
        return "[skipped days key=\(Self.operationKey(turnID)): \(Self.modelDates(outcome.skipped).joined(separator: ", "))\(kept)]"
    }

    static let reviewDescription = "Find days that look missed (nothing logged) or only half logged, and show them on a card where the person unticks days that were real and skips the rest with one tap. Read-only: it skips nothing by itself. Dates are inclusive; null dates check the last 30 days. Today, days before the first log and days already skipped are never included."
    static let skipDescription = "Skip past days right away so they stay out of averages; their food is kept. only_unfinished true finds and skips just the missed and half-logged days of the period, null dates meaning the last 30 days. only_unfinished false skips every day from from_date to to_date, which are then required. keep_dates lists days inside the period that the person said were real. undo_change with the returned undo_key restores all of them."

    /// Joined to the stable rules of every request that offers the tools; it never changes, so the cacheable prefix holds.
    static let instruction = "Skipping days: a skipped day keeps its food and stays out of averages and statistics. Asking to cancel, ignore, skip, exclude, remove or clear days means skip them; never delete meals for it. The app decides which days were missed or only half logged, so never list or judge them yourself from the context. To see, check, choose or go through such days, call review_days: the app shows the list with its own button, so say in one short line what it found, invite them to untick days that were real, and never ask for a confirmation in words. To find and skip them in one go, such as detect my missing or half days and ignore them, call skip_days with only_unfinished true at once, without asking first. Past dates they name, such as cancel December 3 to 9, are skip_days with only_unfinished false and those dates, one call per separate period. Leave the dates null when they name no period. Today, and counting a skipped day again, use set_day_coverage. When they only say they missed logging or were away for days, offer to find those days in one short line and skip nothing yet. "
}
