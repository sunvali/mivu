import Foundation

/// One option Pip suggested before a meal: an estimate for a typical serving that nobody has eaten.
/// It lives on its Coach turn and never counts toward a day.
struct CoachPick: Codable, Equatable, Sendable {
    var name: String
    var reason: String
    var nutrition: NutritionValues
    var checks: [FoodCheck]? = nil
    var groups: [String]? = nil
}

/// Pip's picks: the options `suggest_options` carries, their rules for the model, and how a later turn reads them.
/// Independent of the store and UI, like the other Coach analysis.
enum CoachPicks {
    /// What a stored or restored turn may hold: a card stays bounded however it arrived.
    static func isValid(_ picks: [CoachPick]) -> Bool {
        (2...4).contains(picks.count) && ((try? JSONEncoder().encode(picks).count) ?? .max) <= 4096
    }

    /// The model's options, or `invalidArguments`, which the engine hands back for one corrected call.
    /// `watched` lists the subjects the person watches (gluten): every option must then carry its mark.
    static func parse(_ raw: Any?, watched: [String]) throws -> [CoachPick] {
        guard let rows = raw as? [[String: Any]] else { throw CoachError.invalidArguments }
        let picks = try rows.map { row -> CoachPick in
            guard Set(row.keys).isSubset(of: ["name", "reason", "kcal", "carbs", "protein", "fat", "checks", "groups"]) else { throw CoachError.invalidArguments }
            // The reason is drawn on the card as written, so a number in it would skip the reply's number check.
            // A name keeps the menu's own digits (7 Up, a 12-inch pizza).
            func words(_ key: String, _ limit: Int, numbers: Bool = false) throws -> String {
                guard let text = (row[key] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), (1...limit).contains(text.count),
                      !text.contains(where: \.isNewline), numbers || CoachReplyCheck.numbers(in: text).isEmpty else { throw CoachError.invalidArguments }
                return text
            }
            func nutrient(_ key: String, _ limit: Double) throws -> Double? {
                guard let value = row[key], !(value is NSNull) else { return nil }
                guard let number = CoachTools.number(value), (0...limit).contains(number) else { throw CoachError.invalidArguments }
                return number
            }
            let pick = CoachPick(name: try words("name", 60, numbers: true), reason: try words("reason", 120),
                nutrition: NutritionValues(kcal: try nutrient("kcal", 5000), carbs: try nutrient("carbs", 1000), protein: try nutrient("protein", 1000), fat: try nutrient("fat", 1000)),
                checks: CoachTools.checks(row["checks"]), groups: CoachTools.groups(row["groups"]))
            // An unmarked option would read as fine to eat.
            guard watched.allSatisfy({ subject in pick.checks?.contains { $0.about == subject } == true }) else { throw CoachError.invalidArguments }
            return pick
        }
        guard isValid(picks), Set(picks.map { $0.name.lowercased() }).count == picks.count else { throw CoachError.invalidArguments }
        return picks
    }

    /// The tool result: the options as the app showed them, so numbers Pip repeats in prose are grounded.
    static func output(_ picks: [CoachPick]) throws -> String {
        "{\"logged\":false,\"shown\":true,\"options\":\(try coachJSON(picks))}"
    }

    /// The options of an earlier reply as one line for the model, without reasons, so "I had the salmon" finds its numbers.
    static func line(_ picks: [CoachPick]) -> String {
        func number(_ label: String, _ value: Double?) -> String? {
            value.map { "\(label) \($0.formatted(.number.precision(.fractionLength(0...1)).grouping(.never).locale(Locale(identifier: "en_US_POSIX"))))" }
        }
        return "[picks " + picks.map { pick in
            let numbers = [number("kcal", pick.nutrition.kcal), number("carbs", pick.nutrition.carbs), number("protein", pick.nutrition.protein), number("fat", pick.nutrition.fat)].compactMap { $0 }
            let parts = [pick.name] + (numbers.isEmpty ? [] : [numbers.joined(separator: " ")]) + (pick.checks ?? []).map { "\($0.about) \($0.level.rawValue)" }
                + (pick.groups.map { [$0.isEmpty ? "free food" : "groups " + $0.joined(separator: ",")] } ?? [])
            return parts.joined(separator: " | ")
        }.joined(separator: "; ") + "]"
    }

    static let toolDescription = "Show 2 to 4 options the person could eat as cards with one-tap logging, following the Pip's picks rules. Read-only: it saves nothing and the options are not eaten food. The result echoes the options the app showed."

    /// Joined to the stable rules of every request that offers the tool; it never changes, so the cacheable prefix holds.
    static let instruction = "Pip's picks: when the person asks what to order, eat, cook or choose before eating, with or without a photo of a menu, a fridge or a shelf, call suggest_options once, after reading get_progress for today and get_preferences. This replaces recommending foods in prose alone, also when they name the foods to choose between. A question about a single food, such as is rice ok, is answered in words without it. A photo of a menu, a fridge or a shelf sent with such a question shows what they could eat, never what they ate: log nothing from it. Offer 2 to 4 options that fit what is left of their day and their preferences, best fit first; from a photo offer only what is visible in it, named as the menu names it; without a photo offer ordinary dishes that suit the place or the foods they mention. kcal, carbs, protein and fat are your uncertain estimates for one typical serving; use null for a value you cannot estimate. name is short and plain. reason is one short sentence in the person's language saying why the option fits, for example High in protein and light enough to leave room for dinner. reason never contains a number. When food check rules apply, set checks on every option by those rules, judging from the menu text or the photo. A dish cooked in a restaurant or other unknown kitchen is never none for a strict subject, because how it is made is unknown: use may unless it is contains. Leave out a dish that contains a strict subject unless the person asked about it or too few others exist, and never give it a reason that says it fits. Never write or say that an option is safe or free of something; the app adds its own line telling the person to ask the kitchen. When portion rules apply, set groups on every option by those rules. After the tool returns, reply in one or two short sentences that name your first pick and how it fits what is left; do not list the options or repeat all their numbers, because the cards show them. Later, when the person says they had, ate or chose one of those options, in a reply to that message or in their own words, it is a consumption statement: the [picks …] line on that message carries each option's numbers, so call log_food for today with that option as 1 serving, with its name, kcal, carbs, protein and fat and its checks and groups, unless they describe a different food or amount. "
}
