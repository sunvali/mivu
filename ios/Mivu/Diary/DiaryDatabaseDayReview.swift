import Foundation
import SQLite3

extension DiaryTransaction {
    private struct LoggedDay {
        var localDate: String
        var rows: [TrackingDay]
        var mealCount = 0
        var isPending = false
        /// What Progress counts: the foods whose calories are known.
        var countedKcal: Double?
        var hasUnknownKcal = false
        var isSkipped: Bool { !rows.isEmpty && rows.allSatisfy { $0.completeness == .untracked } }
        var isConfirmed: Bool { rows.contains { $0.completeness == .complete } }
        var listed: DayReview.Day { .init(localDate: localDate, mealCount: mealCount, kcal: hasUnknownKcal ? nil : countedKcal, counted: isConfirmed ? true : nil, pending: isPending ? true : nil) }
    }
    /// Every date from `from` through `to`, oldest first, whether or not a day exists for it.
    private func loggedDays(from: String, to: String) throws -> [LoggedDay] {
        let rows = try records("day", clause: "json_extract(CAST(payload AS TEXT), '$.localDate') BETWEEN ? AND ?", values: [.text(from), .text(to)]).map { try database.decode(TrackingDay.self, $0) }
        let byDate = Dictionary(grouping: rows, by: \.localDate)
        var days: [LoggedDay] = [], date = from
        while date <= to {
            var day = LoggedDay(localDate: date, rows: byDate[date] ?? [])
            for row in day.rows {
                let summary = try daySummary(row)
                day.mealCount += summary.savedMealCount; day.isPending = day.isPending || summary.pendingMealCount > 0
                guard summary.savedMealCount > 0 else { continue }
                if let kcal = summary.totals.kcal { day.countedKcal = (day.countedKcal ?? 0) + kcal }
                // The summary counts a food missing any nutrient; only missing calories make a day impossible to judge.
                if summary.totals.unknownItemCount > 0 {
                    day.hasUnknownKcal = try day.hasUnknownKcal || database.mutationInteger("SELECT COUNT(*) FROM item i JOIN meal m ON m.id = i.parent WHERE m.parent = ? AND json_extract(CAST(m.payload AS TEXT), '$.revision') > 0 AND json_extract(CAST(i.payload AS TEXT), '$.nutrition.kcal') IS NULL", [.text(row.id.uuidString)]) > 0
                }
            }
            days.append(day); date = DiaryReport.shift(date, by: 1)
        }
        return days
    }
    private func today(_ now: Date) throws -> String {
        let waking = wakingDateLabel(now, zone: head.profile.timeZoneID)
        // The open day can trail the clock before it rolls over, or lead it after flying west.
        return try head.activeDayID.map { min(try database.trackingDay(id: $0).localDate, waking) } ?? waking
    }

    /// The period's days that are not skipped yet; with `onlyUnfinished`, those with nothing logged or under half of that day's calorie target.
    /// Never today, never before the first log, at most a year back.
    func dayReview(from: String?, to: String?, onlyUnfinished: Bool, now: Date) throws -> DayReview {
        let yesterday = DiaryReport.shift(try today(now), by: -1), last = min(to ?? yesterday, yesterday)
        let statement = try database.domainStatement("SELECT MIN(json_extract(CAST(d.payload AS TEXT), '$.localDate')) FROM day d WHERE EXISTS (SELECT 1 FROM meal m WHERE m.parent = d.id AND json_extract(CAST(m.payload AS TEXT), '$.revision') > 0)")
        defer { sqlite3_finalize(statement) }
        let hasFood = try database.mutationStep(statement) && sqlite3_column_type(statement, 0) != SQLITE_NULL
        let first = max(from ?? DiaryReport.shift(last, by: -29), hasFood ? try database.mutationText(statement, 0) : last, DiaryReport.shift(yesterday, by: 1 - DayReview.maximumDays))
        guard hasFood, first <= last else { return DayReview(from: min(first, last), to: last, days: []) }
        let days = try loggedDays(from: first, to: last).filter { day in
            guard !day.isSkipped, !day.rows.contains(where: { $0.id == head.activeDayID }) else { return false }
            guard onlyUnfinished else { return true }
            guard !day.isPending, !day.isConfirmed else { return false }
            if day.mealCount == 0 { return true }
            guard let kcal = day.listed.kcal, let target = try goal(on: day.localDate)?.targets.kcal, target > 0 else { return false }
            return kcal * 2 < target
        }
        return DayReview(from: first, to: last, days: days.map(\.listed))
    }

    /// As Progress shows it: the mean of closed days with known calories in the 30 days ending today.
    private func monthAverage(_ now: Date) throws -> Double? {
        let end = try today(now)
        let values = try loggedDays(from: DiaryReport.shift(end, by: -29), to: end).filter { !$0.isSkipped && !$0.rows.contains { $0.id == head.activeDayID } }.compactMap(\.countedKcal)
        return values.isEmpty ? nil : values.reduce(0, +) / Double(values.count)
    }

    /// Marks the days and returns what they were, joined to an earlier skip of the same turn so one Undo covers both. The caller stores it.
    private func commitSkip(_ found: DayReview, keep: Set<String>, turn: CoachTurn, now: Date) throws -> DayReview {
        var review = found, outcome = DayReview.Outcome()
        outcome.averageBefore = try monthAverage(now)
        for day in found.days {
            let isKept = keep.contains(day.localDate)
            if isKept { outcome.kept.append(day.localDate) } else { outcome.skipped.append(day.localDate) }
            let zone = head.profile.timeZoneID
            var rows = try records("day", clause: "json_extract(CAST(payload AS TEXT), '$.localDate') = ?", values: [.text(day.localDate)]).map { try database.decode(TrackingDay.self, $0) }
            for row in rows where row.completeness != .unknown { outcome.before[row.id.uuidString] = row.completeness }
            // An empty day the person keeps has nothing to count, so it stays as it was.
            if isKept && day.mealCount == 0 { continue }
            if rows.isEmpty {
                let added = try resolveDay(localDate: day.localDate, timeZoneID: zone, at: diaryDateOnlyInstant(day.localDate, zone: zone))
                rows = [added]; outcome.added.append(added.id.uuidString)
            }
            for var row in rows { row.completeness = isKept ? .complete : .untracked; try saveDay(row) }
        }
        outcome.averageAfter = try monthAverage(now)
        if let earlier = turn.dayReview, let prior = earlier.outcome {
            review.from = min(earlier.from, found.from); review.to = max(earlier.to, found.to)
            review.days = (earlier.days + found.days).sorted { $0.localDate < $1.localDate }
            outcome.skipped = (prior.skipped + outcome.skipped).sorted(); outcome.kept = (prior.kept + outcome.kept).sorted()
            outcome.before.merge(prior.before) { _, first in first }; outcome.averageBefore = prior.averageBefore
            outcome.added += prior.added
        }
        review.outcome = outcome; review.undone = nil
        return review
    }

    /// Coach's own skip; returns the tool result.
    func skipDays(from: String?, to: String?, onlyUnfinished: Bool, keep: Set<String>, turnID: UUID, now: Date) throws -> String {
        struct Output: Encodable {
            var saved: Bool, skipped_count: Int, skipped: [String], kept_as_real: [String], checked_from: String, checked_to: String
            var undo_key: String?, average_kcal_before: Double?, average_kcal_after: Double?
        }
        guard var turn = try self.turn(id: turnID) else { throw DiaryError.notFound }
        var found = try dayReview(from: from, to: to, onlyUnfinished: onlyUnfinished, now: now)
        // A day an earlier period of this message kept is settled.
        let settled = Set(turn.dayReview?.outcome?.kept ?? []); found.days.removeAll { settled.contains($0.localDate) }
        guard !found.days.isEmpty else {
            return try coachJSON(Output(saved: false, skipped_count: 0, skipped: [], kept_as_real: [], checked_from: found.from, checked_to: found.to))
        }
        let all = Set(found.days.map(\.localDate)), review = try commitSkip(found, keep: keep, turn: turn, now: now)
        turn.dayReview = review; try saveTurn(turn)
        let skipped = all.subtracting(keep).sorted()
        return try coachJSON(Output(saved: true, skipped_count: skipped.count, skipped: DayReview.modelDates(skipped), kept_as_real: DayReview.modelDates(all.intersection(keep).sorted()),
            checked_from: found.from, checked_to: found.to, undo_key: DayReview.operationKey(turnID),
            average_kcal_before: review.outcome?.averageBefore?.rounded(), average_kcal_after: review.outcome?.averageAfter?.rounded()))
    }

    /// The listed days that changed since the list was made, or were skipped elsewhere: the card leaves them alone.
    func settledDays(_ review: DayReview, now: Date) throws -> Set<String> {
        guard let first = review.days.first?.localDate, let last = review.days.last?.localDate else { return [] }
        let live = try dayReview(from: first, to: last, onlyUnfinished: false, now: now).days
        return Set(review.days.filter { !live.contains($0) }.map(\.localDate))
    }

    /// The list card's button.
    func skipReviewedDays(turnID: UUID, keep: Set<String>, now: Date) throws {
        guard var turn = try self.turn(id: turnID), var review = turn.dayReview else { throw DiaryError.notFound }
        guard review.outcome == nil else { throw DiaryError.staleRevision }
        let listed = review.days, settled = try settledDays(review, now: now)
        review.days.removeAll { settled.contains($0.localDate) }
        review = try commitSkip(review, keep: keep, turn: turn, now: now)
        review.days = listed
        turn.dayReview = review; try saveTurn(turn)
    }

    /// Restores each day only while it is still as the skip left it; returns the dates that count again.
    @discardableResult func undoDaySkip(turnID: UUID) throws -> [String] {
        guard var turn = try self.turn(id: turnID), var review = turn.dayReview else { throw DiaryError.notFound }
        guard let outcome = review.outcome else { throw DiaryError.staleRevision }
        review.outcome = nil; review.undone = true; turn.dayReview = review; try saveTurn(turn)
        // A diary that names a missing day can be neither exported nor backed up, so such a day stays.
        let added = outcome.added.isEmpty ? [] : Set(outcome.added).subtracting(try namedDayIDs())
        for (dates, written) in [(outcome.skipped, DayCompleteness.untracked), (outcome.kept, .complete)] {
            for date in dates {
                for record in try records("day", clause: "json_extract(CAST(payload AS TEXT), '$.localDate') = ?", values: [.text(date)]) {
                    var row = try database.decode(TrackingDay.self, record)
                    guard row.completeness == written else { continue }
                    if added.contains(record.id), row.id != head.activeDayID, try !dayHasRecords(record.id) { try removeDay(row.id); continue }
                    row.completeness = outcome.before[row.id.uuidString] ?? .unknown; try saveDay(row)
                }
            }
        }
        return outcome.skipped
    }
    private func dayHasRecords(_ id: String) throws -> Bool {
        try database.mutationInteger("SELECT EXISTS(SELECT 1 FROM meal WHERE parent = ?1) OR EXISTS(SELECT 1 FROM weight WHERE parent = ?1) OR EXISTS(SELECT 1 FROM workout WHERE parent = ?1) OR EXISTS(SELECT 1 FROM coach_segment WHERE trackingDayID = ?1)", [.text(id)]) == 1
    }
    /// Days the chat names, and days foods were entered on by hand, which a moved meal still names. One pass, however many days are undone.
    private func namedDayIDs() throws -> Set<String> {
        let statement = try database.domainStatement("""
            WITH turn AS (SELECT CAST(payload AS TEXT) AS json FROM coach_turn)
            SELECT json_extract(json, '$.resolvedDayID') FROM turn UNION SELECT json_extract(json, '$.activeDayID') FROM turn
            UNION SELECT json_extract(receipt.value, '$.dayID') FROM turn, json_each(turn.json, '$.receipts') AS receipt
            UNION SELECT target.value FROM submission, json_tree(CAST(submission.payload AS TEXT), '$.manualAcceptance.target') AS target WHERE target.key = 'dayID'
            """)
        defer { sqlite3_finalize(statement) }
        var ids: Set<String> = []
        while try database.mutationStep(statement) { if sqlite3_column_type(statement, 0) != SQLITE_NULL { ids.insert(try database.mutationText(statement, 0)) } }
        return ids
    }
    private func removeDay(_ id: UUID) throws {
        try removeContribution(table: "day", rowID: id.uuidString)
        try database.execute("DELETE FROM day WHERE id = ?", [.text(id.uuidString)]); changes.dayIDs.insert(id)
    }
}
