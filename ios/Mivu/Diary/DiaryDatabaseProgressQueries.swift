import Foundation
import SQLite3

struct TopFood: Equatable, Sendable {
    let name: String
    let kcal: Double
    let count: Int
}

extension DiaryDatabase {
    /// Whether any tracking day is older than `date`, so paging back can skip empty weeks.
    func hasDays(before date: String, expectedProfileID: UUID) throws -> Bool {
        guard validLocalDate(date) else { throw CoachError.invalidArguments }
        return try domainRead(expectedProfileID: expectedProfileID) { _ in
            try mutationInteger("SELECT EXISTS(SELECT 1 FROM day WHERE json_extract(CAST(payload AS TEXT), '$.localDate') < ?)", [.text(date)]) != 0
        }
    }

    /// Distinct diary days holding at least one saved meal; proposals awaiting acceptance do not count.
    func loggedDayCount(expectedProfileID: UUID) throws -> Int {
        try domainRead(expectedProfileID: expectedProfileID) { _ in
            try mutationInteger("SELECT COUNT(DISTINCT parent) FROM meal WHERE json_extract(CAST(payload AS TEXT), '$.revision') > 0")
        }
    }

    /// Saved foods with known energy, grouped by case- and space-insensitive name; the newest spelling names the group.
    func topFoods(from start: String, through end: String, limit: Int, expectedProfileID: UUID) throws -> [TopFood] {
        guard validLocalDate(start), validLocalDate(end), limit > 0 else { throw CoachError.invalidArguments }
        return try domainRead(expectedProfileID: expectedProfileID) { _ in
            let name = "trim(json_extract(CAST(i.payload AS TEXT), '$.name'))", kcal = "json_extract(CAST(i.payload AS TEXT), '$.nutrition.kcal')"
            // SQLite takes the bare `name` column from the row that holds MAX(eatenAt).
            let statement = try domainStatement("SELECT \(name), SUM(\(kcal)), COUNT(*), MAX(json_extract(CAST(m.payload AS TEXT), '$.eatenAt')) FROM item i JOIN meal m ON m.id = i.parent JOIN day d ON d.id = m.parent WHERE json_extract(CAST(m.payload AS TEXT), '$.revision') > 0 AND json_extract(CAST(d.payload AS TEXT), '$.localDate') BETWEEN ? AND ? AND \(kcal) IS NOT NULL GROUP BY lower(\(name)) ORDER BY 2 DESC, 1 LIMIT ?", [.text(start), .text(end), .integer(limit)])
            defer { sqlite3_finalize(statement) }
            var foods: [TopFood] = []
            while try mutationStep(statement) {
                foods.append(TopFood(name: try mutationText(statement, 0), kcal: sqlite3_column_double(statement, 1), count: Int(sqlite3_column_int64(statement, 2))))
            }
            return foods
        }
    }

    func progressRange(endingOn: String, days: Int, finalizingTurnID: UUID? = nil, includeDailyReports: Bool = false, includeHealth: Bool = false, expectedProfileID: UUID) throws -> CoachProgress {
        // Only the Progress screen asks for a quarter or a year; the Coach stays on 1/7/30.
        guard validLocalDate(endingOn), (includeDailyReports ? [1, 7, 30, 91, 365] : [1, 7, 30]).contains(days) else { throw CoachError.invalidArguments }
        return try domainRead(expectedProfileID: expectedProfileID) { head in
            let transaction = DiaryTransaction(database: self, head: head), zone = head.profile.timeZoneID
            if let id = finalizingTurnID { guard try transaction.turn(id: id) != nil else { throw DiaryError.notFound } }
            let length = max(37, days), horizon = ProgressAnalytics.window(endingOn: endingOn, days: length, offset: 0, zone: zone)
            guard horizon.count == length else { throw DiaryError.invalidData }
            var reports: [String: DailyProgress] = [:], latest: [String: WeightEntry] = [:]
            var savedFoodDates: Set<String> = []
            var weights: [(Int, CoachWeightReference)] = [], workouts: [(Int, WorkoutReference)] = [], workoutCount = 0
            for label in horizon {
                let rows = try transaction.records("day", clause: "json_extract(CAST(payload AS TEXT), '$.localDate') = ?", values: [.text(label)])
                let tracked = try rows.map { row in let day = try decode(TrackingDay.self, row); try validateTrackingDayFields(day); return day }
                var totals: [NutritionTotals] = [], dayWorkouts: [WorkoutSession] = [], travel = false
                for day in tracked {
                    let summary = try transaction.daySummary(day)
                    if summary.savedMealCount > 0 { savedFoodDates.insert(label) }
                    totals.append(summary.totals); travel = travel || summary.isTravelDay
                    for row in try transaction.records("weight", clause: "parent = ?", values: [.text(day.id.uuidString)]) {
                        let weight = try decode(WeightEntry.self, row); try validateWeightFields(weight)
                        weights.append((row.ordinal, CoachWeightReference(localDate: label, record: weight)))
                    }
                    // Coach never sees Apple Health workouts or their calories.
                    var listed: [(Int, WorkoutSession)] = []
                    for row in try transaction.records("workout", clause: "parent = ?", values: [.text(day.id.uuidString)]) {
                        let workout = try decode(WorkoutSession.self, row); try validateWorkoutFields(workout)
                        if includeHealth || !workout.isFromHealth { listed.append((row.ordinal, workout)) }
                    }
                    dayWorkouts += listed.map(\.1)
                    if label >= horizon[horizon.count - days] {
                        workoutCount += listed.count
                        workouts += listed.suffix(100).map { ($0.0, WorkoutReference(id: $0.1.id, dayID: day.id, localDate: label, revision: $0.1.revision, kind: $0.1.kind, durationMinutes: $0.1.durationMinutes)) }
                        workouts = Array(workouts.sorted { $0.0 < $1.0 }.suffix(100))
                    }
                }
                reports[label] = ProgressAnalytics.daily(localDate: label, days: tracked, subtotals: totals, hasFood: savedFoodDates.contains(label), activeDayID: head.activeDayID, goal: try transaction.goal(on: label), workouts: dayWorkouts, isTravelDay: travel)
            }
            var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: zone)!
            let start = calendar.startOfDay(for: try diaryDateOnlyInstant(horizon[0], zone: zone))
            let end = calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: try diaryDateOnlyInstant(endingOn, zone: zone)))!
            for row in try transaction.records("weight", clause: "parent IS NULL AND json_extract(CAST(payload AS TEXT), '$.measuredAt') >= ? AND json_extract(CAST(payload AS TEXT), '$.measuredAt') < ?", values: [.real(start.timeIntervalSinceReferenceDate), .real(end.timeIntervalSinceReferenceDate)]) {
                let weight = try decode(WeightEntry.self, row); try validateWeightFields(weight)
                weights.append((row.ordinal, CoachWeightReference(localDate: diaryDateLabel(weight.measuredAt, zone: zone), record: weight)))
            }
            weights.sort { $0.0 < $1.0 }
            for (_, reference) in weights {
                let entry = reference.record
                if let prior = latest[reference.localDate], prior.measuredAt > entry.measuredAt || (prior.measuredAt == entry.measuredAt && prior.revision >= entry.revision) { continue }
                latest[reference.localDate] = entry
            }
            let labels = Array(horizon.suffix(days)), references = weights.map(\.1).filter { $0.localDate >= labels[0] }
            let complete = horizon.suffix(28).compactMap { reports[$0] }.filter { $0.status == .closed && $0.foodTotals?.kcal != nil }.count
            var newestWeight: CoachWeightReference?
            if includeDailyReports {
                let query = try domainStatement("SELECT w.id, w.payload, json_extract(CAST(d.payload AS TEXT), '$.localDate') FROM weight w LEFT JOIN day d ON d.id = w.parent ORDER BY json_extract(CAST(w.payload AS TEXT), '$.measuredAt') DESC, json_extract(CAST(w.payload AS TEXT), '$.revision') DESC, w.ordinal LIMIT 1")
                defer { sqlite3_finalize(query) }
                if try mutationStep(query) {
                    let value = try decode(WeightEntry.self, Record(id: mutationText(query, 0), ordinal: 0, payload: mutationBlob(query, 1)))
                    let date = try sqlite3_column_type(query, 2) == SQLITE_NULL ? diaryDateLabel(value.measuredAt, zone: zone) : mutationText(query, 2)
                    newestWeight = CoachWeightReference(localDate: date, record: value)
                }
            }
            // Coach gets the newest few; the Progress screen lists a whole range.
            let exposed = try domainStatement("SELECT json_extract(CAST(d.payload AS TEXT), '$.localDate'), trim(json_extract(CAST(i.payload AS TEXT), '$.name')), c.value FROM item i JOIN meal m ON m.id = i.parent JOIN day d ON d.id = m.parent, json_each(CAST(i.payload AS TEXT), '$.checks') c WHERE json_extract(CAST(m.payload AS TEXT), '$.revision') > 0 AND json_extract(CAST(d.payload AS TEXT), '$.localDate') BETWEEN ? AND ? AND json_extract(c.value, '$.level') IN ('contains', 'may') ORDER BY 1 DESC, m.ordinal DESC, i.ordinal LIMIT ?", [.text(labels[0]), .text(endingOn), .integer(includeDailyReports ? 1000 : 60)])
            defer { sqlite3_finalize(exposed) }
            var exposures: [FoodExposure] = []
            while try mutationStep(exposed) {
                guard let check = try? JSONDecoder().decode(FoodCheck.self, from: Data(mutationText(exposed, 2).utf8)) else { continue }
                exposures.append(FoodExposure(localDate: try mutationText(exposed, 0), name: try mutationText(exposed, 1), check: check))
            }
            return CoachProgress(startLocalDate: labels[0], endLocalDate: endingOn, daily: reports[endingOn]!,
                period: days == 1 ? nil : ProgressAnalytics.period(endingOn: endingOn, days: days, reports: labels.compactMap { reports[$0] }),
                weight: ProgressAnalytics.weight(endingOn: endingOn, zone: zone, latest: latest, completeKcalDays: complete),
                weights: Array(references.suffix(40)), workouts: workouts.map(\.1), omittedWeightCount: max(0, references.count - 40), omittedWorkoutCount: max(0, workoutCount - 100), truncated: references.count > 40 || workoutCount > 100,
                dailyReports: includeDailyReports ? labels.compactMap { reports[$0] } : nil,
                displayWeights: includeDailyReports ? labels.compactMap { label in latest[label].map { CoachWeightReference(localDate: label, record: $0) } } : nil,
                latestWeight: newestWeight,
                workoutTotal: includeDailyReports ? try mutationInteger("SELECT rowCount FROM storage_row_count WHERE tableName = 'workout'") : nil,
                savedFoodDates: includeDailyReports ? labels.filter { savedFoodDates.contains($0) } : nil,
                exposures: exposures.isEmpty ? nil : exposures)
        }
    }
}
