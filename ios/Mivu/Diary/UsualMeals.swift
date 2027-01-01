import Foundation

/// A meal the person keeps eating at about the same time, offered to log again with one tap.
struct UsualMeal: Equatable, Sendable {
    /// The version eaten on the most days; a tap logs exactly its foods and amounts.
    var meal: MealReadModel
    var kcal: Int
    /// When it is usually eaten, in minutes after midnight.
    var minute: Int
    var slot: MealSlot { MealSlot.at(hour: minute / 60) }
    var title: String {
        // The app has three meals; a light bite in the afternoon or evening is none of them.
        if slot != .breakfast, kcal < 200 || (kcal < 400 && (15 * 60..<17 * 60 + 30).contains(minute)) { return String(localized: "Usual snack") }
        return slot.usualTitle
    }
}

/// Decides what counts as usual, and when to offer it. Worked out from the diary each time, so nothing extra is stored.
enum UsualMeals {
    /// Three weeks: long enough for a weekend habit, short enough to forget an old one.
    static let days = 21
    /// The clock offers go by; UI tests pin it.
    static var now: Date {
        #if DEBUG
        if let fixed = UsualMealsUITestFixture.now { return fixed }
        #endif
        return Date()
    }

    private struct Candidate {
        struct Food { var words: Set<String>, kcal: Double; var weight: Double { kcal + 20 } }
        var source: RecentMeal
        var minute: Int
        /// Nil when a food has no calories: the meal then shows that something was eaten, but cannot be offered.
        var foods: [Food]?

        /// Most of what was eaten is the same. Foods weigh by their calories, so an extra banana is a detail and a shared coffee proves nothing.
        func isLike(_ other: Candidate) -> Bool {
            guard abs(minute - other.minute) <= 120, let foods, var left = other.foods else { return false }
            let total = (foods + left).reduce(0) { $0 + $1.weight }
            var shared = 0.0
            for food in foods {
                guard let index = left.firstIndex(where: { same(food, $0) }) else { continue }
                shared += food.weight + left.remove(at: index).weight
            }
            return shared >= total * 0.6
        }
        private func same(_ a: Food, _ b: Food) -> Bool {
            if a.words == b.words { return true }
            let common = a.words.intersection(b.words).count
            return common * 2 >= a.words.union(b.words).count && abs(a.kcal - b.kcal) <= 0.3 * max(a.kcal, b.kcal)
        }
        /// The same foods in the same amounts, whatever order they were logged in.
        var version: String {
            source.meal.items.map { "\(FoodName.words($0.name))\($0.quantity)\(FoodName.words($0.unit))" }.sorted().joined()
        }
    }

    /// The person's usual meals, strongest first. `recent` is newest first, as the diary reads it.
    static func find(_ recent: [RecentMeal], calendar: Calendar) -> [UsualMeal] {
        let meals = recent.filter { $0.meal.isSaved && $0.meal.timePrecision != .dateOnly && !$0.meal.items.isEmpty }.map { entry in
            let known = entry.meal.items.allSatisfy { $0.nutrition.kcal != nil }
            return Candidate(source: entry, minute: minute(of: entry.meal, calendar), foods: known ? entry.meal.items.map {
                .init(words: Set(FoodName.words($0.name)), kcal: $0.nutrition.kcal ?? 0)
            } : nil)
        }
        let ranked = meals.compactMap { meal -> (group: [Candidate], minute: Int, lately: Int, days: Int)? in
            let group = meals.filter(meal.isLike), days = Set(group.map(\.source.localDate))
            guard days.count >= 3 else { return nil }
            let usualMinute = group.map(\.minute).sorted()[group.count / 2]
            // Days with any meal around that time: a day without one was skipped or not logged, and says nothing.
            let recorded = Set(meals.filter { abs($0.minute - usualMinute) <= 120 }.map(\.source.localDate)).sorted(by: >)
            let lately = recorded.prefix(7).filter(days.contains).count
            guard lately >= 2, days.count * 10 >= recorded.count * 3 else { return nil }
            return (group, usualMinute, lately, days.count)
        }.enumerated().sorted { ($1.element.lately, $1.element.days, $0.offset) < ($0.element.lately, $0.element.days, $1.offset) }.map(\.element)
        var found: [UsualMeal] = []
        for entry in ranked where !found.contains(where: { abs($0.minute - entry.minute) < 90 }) {
            let versions = Dictionary(grouping: entry.group, by: \.version).mapValues { Set($0.map(\.source.localDate)).count }
            let most = versions.values.max()
            guard let meal = entry.group.first(where: { versions[$0.version] == most })?.source.meal, let kcal = meal.totals.kcal else { continue }
            found.append(UsualMeal(meal: meal, kcal: Int(kcal.rounded()), minute: entry.minute))
        }
        return found
    }

    /// The usual meal to offer now: around its time, and only while nothing was eaten for it. Skipping it ends the offer too.
    static func offer(_ usuals: [UsualMeal], minute now: Int, todaysMeals: [MealReadModel], calendar: Calendar) -> UsualMeal? {
        usuals.filter { usual in
            (usual.minute - 90...usual.minute + 180).contains(now) && !todaysMeals.contains { meal in
                guard (usual.minute - 120...usual.minute + 180).contains(minute(of: meal, calendar)) else { return false }
                // A coffee before breakfast is not breakfast; a meal still being worked out might be.
                guard meal.isSaved, meal.items.allSatisfy({ $0.nutrition.kcal != nil }), let kcal = meal.totals.kcal else { return true }
                return kcal * 2 >= Double(usual.kcal)
            }
        }.min { abs($0.minute - now) < abs($1.minute - now) }
    }

    /// Tells Coach which saved meals are usual, so "log my usual breakfast" copies the same meal the one-tap offer does.
    static func instruction(_ usuals: [UsualMeal]) throws -> String {
        struct Usual: Encodable { var meal: String, meal_id: UUID, foods: [String] }
        guard !usuals.isEmpty else { return "" }
        let list = usuals.map { usual in
            let meal = switch usual.slot { case .breakfast: "breakfast"; case .lunch: "lunch"; case .dinner: "dinner or evening snack" }
            return Usual(meal: meal, meal_id: usual.meal.id, foods: usual.meal.items.map(\.name))
        }
        return "Usual meals the app found in their diary: \(try coachJSON(list)). When they ask to log a usual meal without changes, call get_meal on its meal_id, then copy_meal. Do not bring them up otherwise. "
    }

    static func minute(of meal: MealReadModel, _ calendar: Calendar) -> Int { minute(of: meal.eatenAt, calendar) }
    static func minute(of date: Date, _ calendar: Calendar) -> Int { calendar.component(.hour, from: date) * 60 + calendar.component(.minute, from: date) }
}
