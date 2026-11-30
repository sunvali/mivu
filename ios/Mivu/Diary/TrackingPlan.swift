import Foundation

/// A group a dietitian's list counts a food in. In the order the app shows protein, carbs and fat.
enum FoodGroup: String, Codable, CaseIterable, Sendable {
    case protein, carb, fat

    /// The stored nutrient this group is counted from.
    func grams(_ nutrition: NutritionValues) -> Double? {
        switch self { case .protein: nutrition.protein; case .carb: nutrition.carbs; case .fat: nutrition.fat }
    }

    /// "2 protein": a count with its group, noun-free so it translates.
    func counted(_ shown: String) -> String {
        switch self {
        case .protein: String(localized: "\(shown) protein", comment: "Portions of protein a food, meal or day counts for, e.g. 2 protein")
        case .carb: String(localized: "\(shown) carb", comment: "Portions of carbohydrate a food, meal or day counts for, e.g. 2 carb")
        case .fat: String(localized: "\(shown) fat", comment: "Portions of fat a food, meal or day counts for, e.g. 1 fat")
        }
    }
}

/// One number per group: portions eaten, a daily budget, or grams in one portion.
struct PortionValues: Codable, Equatable, Sendable {
    var carb: Double? = nil
    var protein: Double? = nil
    var fat: Double? = nil

    subscript(group: FoodGroup) -> Double? {
        get { switch group { case .carb: carb; case .protein: protein; case .fat: fat } }
        set { switch group { case .carb: carb = newValue; case .protein: protein = newValue; case .fat: fat = newValue } }
    }
}

/// How a person tracks, saved on the dated goal so earlier days keep the plan they were logged under.
/// A later plan is a new kind, its own fields here and its own views.
struct TrackingPlan: Codable, Equatable, Sendable {
    /// The kinds this build offers under "How you track".
    static let kinds = ["calories", "portions"]
    static let defaultSizes = PortionValues(carb: 15, protein: 13, fat: 5)

    /// A string, so a backup from a newer build with another kind still loads; an unknown kind reads as calories.
    var kind: String
    /// Portions a day; nil is a group without a number. Kept while the kind is calories, for the next time.
    var budget = PortionValues()
    /// Grams of the group's nutrient in one portion.
    var sizes = TrackingPlan.defaultSizes

    var isPortions: Bool { kind == "portions" }

    static func suggestedBudget(_ targets: NutritionValues, sizes: PortionValues) -> PortionValues {
        var budget = PortionValues()
        for group in FoodGroup.allCases {
            if let grams = group.grams(targets), let size = sizes[group], size > 0 { budget[group] = (grams / size * 2).rounded() / 2 }
        }
        return budget
    }

    /// Switches to portions, suggesting a budget only when none was ever set.
    mutating func turnOn(targets: NutritionValues) {
        kind = "portions"
        if budget == PortionValues() { budget = Self.suggestedBudget(targets, sizes: sizes) }
    }
}

/// The one calculation every screen and Coach read: foods and portion sizes in, portions out.
enum Portions {
    /// Unrounded portions per group. A food never grouped counts from its grams in every group; a grouped food only in its own.
    static func used(_ items: [FoodItem], sizes: PortionValues) -> PortionValues {
        var total = PortionValues(carb: 0, protein: 0, fat: 0)
        for item in items {
            for group in FoodGroup.allCases where item.groups?.contains(group.rawValue) ?? true {
                guard let grams = group.grams(item.nutrition), let size = sizes[group], size > 0 else { continue }
                total[group] = (total[group] ?? 0) + grams / size
            }
        }
        return total
    }

    /// To the nearest half: "0", "½", "1", "1½".
    static func shown(_ value: Double) -> String {
        let halves = Int((abs(value) * 2).rounded()), whole = halves / 2
        if halves % 2 == 0 { return whole.formatted() }
        return whole == 0 ? "½" : "\(whole.formatted())½"
    }

    /// "2 protein · 1 carb · ½ fat"; nil when nothing shows above zero.
    static func line(_ used: PortionValues) -> String? {
        let parts = FoodGroup.allCases.compactMap { group -> String? in
            let shown = shown(used[group] ?? 0)
            return shown == "0" ? nil : group.counted(shown)
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}
