import Foundation

/// Pip's letter about one finished week. Every count is made here from the diary, never by a model.
struct WeeklyLetter: Equatable, Sendable, Identifiable {
    enum Line: Equatable, Sendable {
        case logged(days: Int)
        case loggedNear(days: Int, near: Int)
        case favourite(name: String, meals: Int)
        case proteinUp, proteinSteady
        /// The week's average weight against the week before, in kilograms, signed; at least 0.1 either way.
        case weight(kg: Double)
        case weightSteady
        case idea(Idea)
    }
    enum Idea: Equatable, Sendable { case protein, lighter, fuller, keepGoing }

    /// The week's Monday and Sunday, yyyy-MM-dd.
    let start: String
    let end: String
    /// Two to four facts, then one idea.
    let lines: [Line]
    var id: String { end }

    /// What the shared picture shows: weight and protein stay on the phone, and so does a tip, which says what the week lacked.
    var sharedLines: [Line] {
        lines.compactMap {
            switch $0 {
            case .proteinUp, .proteinSteady, .weight, .weightSteady: nil
            case .idea: .idea(.keepGoing)
            default: $0
            }
        }
    }

    /// The last full Monday-to-Sunday week before `today`: the weeks Progress › Calendar draws.
    static func week(before today: String) -> [String] {
        var monday = Calendar(identifier: .gregorian); monday.firstWeekday = 2
        return DiaryWeek.adding(-7, to: today).map { DiaryWeek.dates(containing: $0, calendar: monday) } ?? []
    }

    /// Nil under four logged days or under two facts. `reports` may hold the week before too; `meals` come newest first.
    /// `weightChangeKg` is the report's own week-on-week change for the week's Sunday, the number the morning check-in shows:
    /// it exists only with three weigh-in days in each week, and averages out the daily swings that are mostly water.
    static func compose(week: [String], reports: [DailyProgress], weightChangeKg: Double?, meals: [RecentMeal]) -> WeeklyLetter? {
        guard week.count == 7 else { return nil }
        let byDate = Dictionary(reports.map { ($0.localDate, $0) }, uniquingKeysWith: { $1 })
        let days = week.compactMap { byDate[$0] }
        // Progress's own count of logged days and its own band, so the letter and that screen never disagree.
        let logged = days.filter { $0.status != nil && $0.foodTotals?.kcal != nil }.count
        guard logged >= 4 else { return nil }
        let bands = days.compactMap(ProgressInsights.band), near = bands.filter { $0 == .near }.count
        var lines: [Line] = [near * 2 > bands.count ? .loggedNear(days: logged, near: near) : .logged(days: logged)]
        if let favourite = favourite(meals.filter { week.contains($0.localDate) }) { lines.append(favourite) }
        let before = (1...7).compactMap { DiaryWeek.adding(-$0, to: week[0]).flatMap { byDate[$0] } }
        // Multiplied through so the 10% edges stay exact.
        if let now = protein(days), let then = protein(before) {
            if then > 0, now * 10 >= then * 11 { lines.append(.proteinUp) }
            else if abs(now - then) * 10 <= then { lines.append(.proteinSteady) }
        }
        if let weightChangeKg { lines.append(abs(weightChangeKg) < 0.1 ? .weightSteady : .weight(kg: weightChangeKg)) }
        guard lines.count >= 2 else { return nil }
        return WeeklyLetter(start: week[0], end: week[6], lines: lines + [.idea(idea(days))])
    }

    /// The food in the most meals, at least two. A meal counts a food once; the newest spelling names it and wins a tie.
    private static func favourite(_ meals: [RecentMeal]) -> Line? {
        var newestFirst: [(key: String, name: String)] = [], counts: [String: Int] = [:]
        for recent in meals {
            var inMeal = Set<String>()
            for item in recent.meal.items {
                let name = item.name.trimmingCharacters(in: .whitespacesAndNewlines), key = name.lowercased()
                guard !key.isEmpty, inMeal.insert(key).inserted else { continue }
                if counts[key] == nil { newestFirst.append((key, name)) }
                counts[key, default: 0] += 1
            }
        }
        guard let most = counts.values.max(), most >= 2, let food = newestFirst.first(where: { counts[$0.key] == most }) else { return nil }
        return .favourite(name: food.name, meals: most)
    }

    /// Average protein on closed days, as Progress averages; nil under three known days.
    private static func protein(_ days: [DailyProgress]) -> Double? {
        let known = days.filter { $0.status == .closed }.compactMap { $0.foodTotals?.protein }
        return known.count >= 3 ? known.reduce(0, +) / Double(known.count) : nil
    }

    /// Protein first, with the daily notice's 80% and 60% on one week; then calories 20% off on three days, in one direction.
    private static func idea(_ days: [DailyProgress]) -> Idea {
        let closed = days.filter { $0.status == .closed }
        let short = closed.compactMap { day -> Bool? in
            guard let protein = day.foodTotals?.protein, let target = day.goal?.targets.protein, target > 0 else { return nil }
            return protein < target * 0.8
        }
        if short.count >= 3, short.filter({ $0 }).count * 10 >= short.count * 6 { return .protein }
        let drifts = closed.map { PipNotices.drift($0) }
        return drifts.filter { $0 == 1 }.count >= 3 ? .lighter : drifts.filter { $0 == -1 }.count >= 3 ? .fuller : .keepGoing
    }
}

// MARK: Words

extension WeeklyLetter {
    /// "Nov 30 – Dec 6", as Progress › Calendar titles the same week.
    var dates: String { ProgressInsights.weekTitle(start, end) }
}

extension WeeklyLetter.Line {
    /// One whole sentence per case, so translations keep their grammar. None carries calories, grams or portions.
    func text(unit: String) -> String {
        switch self {
        case .logged(let days): return String(localized: "You logged \(days) of 7 days.")
        case .loggedNear(let days, let near): return String(localized: "You logged \(days) of 7 days, and \(near) of them landed near your calorie target.")
        case .favourite(let name, let meals):
            // The person's own words: kept short, and isolated so a Hebrew name inside an English sentence keeps its order.
            let shown = "\u{2068}" + (name.count > 40 ? name.prefix(40) + "…" : name) + "\u{2069}"
            return String(localized: "The food you logged most was \(shown), in \(meals) meals.")
        case .proteinUp: return String(localized: "Protein was up from the week before.")
        case .proteinSteady: return String(localized: "Protein held steady with the week before.")
        case .weight(let kg):
            let amount = (abs(kg) / (unit == "lb" ? 0.45359237 : 1)).formatted(.number.precision(.fractionLength(1)))
            return kg < 0 ? String(localized: "Your average weight is down \(amount) \(WeightEntry.shownUnit(unit)) from the week before.")
                : String(localized: "Your average weight is up \(amount) \(WeightEntry.shownUnit(unit)) from the week before.")
        case .weightSteady: return String(localized: "Your average weight held steady with the week before.")
        case .idea(.protein): return String(localized: "One idea for this week: add a little protein to breakfast.")
        case .idea(.lighter): return String(localized: "One idea for this week: plan one lighter dinner ahead.")
        case .idea(.fuller): return String(localized: "One idea for this week: keep a snack you like within reach.")
        case .idea(.keepGoing): return String(localized: "Keep going just like this. See you next week!")
        }
    }
}

// MARK: Read or not

/// Whether one week's letter was opened, and the day the morning card carried it. Small and disposable, like the notice log.
struct WeeklyLetterMark: Codable, Equatable, Sendable {
    /// The week's Sunday.
    var week: String
    var opened = false
    var morningDay: String?
}

struct WeeklyLetterStore {
    let defaults: UserDefaults

    /// The saved mark when it is about `week`; a new week starts unread.
    func mark(for profileID: UUID, week: String) -> WeeklyLetterMark {
        let saved = defaults.data(forKey: Self.key(profileID)).flatMap { try? JSONDecoder().decode(WeeklyLetterMark.self, from: $0) }
        return saved.flatMap { $0.week == week ? $0 : nil } ?? WeeklyLetterMark(week: week)
    }
    func save(_ mark: WeeklyLetterMark, for profileID: UUID) {
        defaults.set(try? JSONEncoder().encode(mark), forKey: Self.key(profileID))
    }
    private static func key(_ profileID: UUID) -> String { "pipLetter." + profileID.uuidString }
}
