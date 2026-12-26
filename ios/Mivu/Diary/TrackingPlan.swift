import Foundation

/// A group a dietitian's list counts a food in. In the order the app shows protein, carbs and fat.
enum FoodGroup: String, Codable, CaseIterable, Sendable {
    case protein, carb, fat

    /// The stored nutrient this group is counted from.
    func grams(_ nutrition: NutritionValues) -> Double? {
        switch self { case .protein: nutrition.protein; case .carb: nutrition.carbs; case .fat: nutrition.fat }
    }

    /// The group's name as Today already titles it.
    var title: String {
        switch self { case .protein: String(localized: "Protein"); case .carb: String(localized: "Carbs"); case .fat: String(localized: "Fat") }
    }

    /// The group's portions as a field or spoken title. Whole strings, so no language has to glue a group name to "portions".
    var portionsTitle: String {
        switch self {
        case .protein: String(localized: "Protein portions")
        case .carb: String(localized: "Carb portions")
        case .fat: String(localized: "Fat portions")
        }
    }

    /// The field title for this group's portion size.
    var sizeTitle: String {
        switch self {
        case .protein: String(localized: "Protein in one portion (g)")
        case .carb: String(localized: "Carbs in one portion (g)")
        case .fat: String(localized: "Fat in one portion (g)")
        }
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
    /// Grams a portion may hold. The floor keeps a count finite: a size near zero would make one food thousands of portions.
    static let sizeRange = 0.1...1000.0

    /// A string, so a backup from a newer build with another kind still loads; an unknown kind reads as calories.
    var kind: String
    /// Portions a day; nil is a group without a number. Kept while the kind is calories, for the next time.
    var budget = PortionValues()
    /// Grams of the group's nutrient in one portion.
    var sizes = TrackingPlan.defaultSizes

    var isPortions: Bool { kind == "portions" }

    /// The unsent Coach message the "send my plan" buttons leave for the person to add a photo or text to.
    static var planDraft: String { String(localized: "Here is the plan from my dietitian:") }

    /// A first budget for the person to correct, to the nearest half portion.
    /// It follows the calorie goal, because portions count by food type: a protein food brings its own fat, so dividing
    /// gram targets by portion sizes would hand out far more food than the calories allow. Energy per portion is the
    /// exchange lists' (80 kcal for 15 g of carbs, 75 kcal for 7 g of protein, 45 kcal for 5 g of fat), shared 45 / 40 / 15.
    /// Without a calorie goal there is nothing to add up to, and gram targets are divided by the sizes.
    static func suggestedBudget(_ targets: NutritionValues, sizes: PortionValues) -> PortionValues {
        let plan: [FoodGroup: (share: Double, kcalPerGram: Double)] = [.carb: (0.45, 80.0 / 15), .protein: (0.40, 75.0 / 7), .fat: (0.15, 9)]
        var budget = PortionValues()
        for group in FoodGroup.allCases {
            guard let size = sizes[group], size > 0, let rule = plan[group] else { continue }
            let portions = targets.kcal.map { $0 * rule.share / (size * rule.kcalPerGram) } ?? group.grams(targets).map { $0 / size }
            budget[group] = portions.map { ($0 * 2).rounded() / 2 }
        }
        return budget
    }

    /// The one extra developer message for a person whose goal counts in portions; nil for everyone else.
    static func instruction(_ goal: GoalRecord?) -> String? {
        guard let plan = goal?.plan, plan.isPortions else { return nil }
        func number(_ value: Double?) -> String? { value.map { $0.formatted(.number.precision(.fractionLength(0...1)).locale(Locale(identifier: "en_US_POSIX"))) } }
        let sizes = "\(number(plan.sizes.protein) ?? "13") g of protein, \(number(plan.sizes.carb) ?? "15") g of carbs and \(number(plan.sizes.fat) ?? "5") g of fat in one portion"
        let budget = FoodGroup.allCases.map { "\($0.rawValue) \(number(plan.budget[$0]) ?? "no number")" }.joined(separator: ", ")
        return "Portions: this person counts food in portions, like a dietitian's exchange list, instead of grams. On every item in log_food and append_food set groups to the portion groups that food counts in, by its food type and not by its grams: carb for bread, rice, pasta, cereals, potato, corn, legumes, fruit, sweets and sugary drinks; protein for meat, poultry, fish, eggs, cheese, milk, yogurt and tofu; fat for oil, butter, nuts, seeds, avocado, tahini, mayonnaise and cream. A food counts only in the group its type belongs to, even when it holds other nutrients: eggs are protein only and bread is carb only. Use an empty list for a free food: non-starchy vegetables, water, and coffee or tea without sugar or milk. A mixed dish logged as one item lists every group that is a real part of it, for example pizza is carb, protein and fat. Never compute a portion count yourself: the app divides the food's grams by this person's portion sizes, \(sizes). Their budget in portions a day is \(budget). The results of log_food, append_food and edit_item carry portions, where meal is what that meal cost, dayUsed is the day so far and dayLeft is what remains, negative when over; context.portions has dayUsed and dayLeft for today. After logging, add one short line with what the meal cost and what is left today, read from those numbers and never calculated, in this form: 1 protein and 1 carb. 4 protein and 5 carb left today. Say a count with its group name as written, never proteins or carbs, and write a half as ½. Speak in portions rather than grams unless asked for grams. When the person says their list counts a food differently, correct it at once with edit_item groups and confirm in one short line. Portions are only a way of counting food: never relate them to insulin, medication or any dose, and never present them as medical advice."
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
            for group in FoodGroup.allCases { total[group] = (total[group] ?? 0) + used(group, groups: item.groups, nutrition: item.nutrition, sizes: sizes) }
        }
        return total
    }

    private static func used(_ group: FoodGroup, groups: [String]?, nutrition: NutritionValues, sizes: PortionValues) -> Double {
        guard groups?.contains(group.rawValue) ?? true, let grams = group.grams(nutrition), let size = sizes[group], size > 0 else { return 0 }
        return grams / size
    }

    /// What one food shows beside its amount.
    enum Pill: Equatable {
        case counted(FoodGroup, String), free
        var text: String {
            switch self {
            case .counted(let group, let shown): group.counted(shown)
            case .free: String(localized: "Free", comment: "A food that costs no portions, such as salad vegetables")
            }
        }
    }

    /// A tap on a group chip in the food editor: the group switches, and switching the last one off leaves a free food.
    static func toggling(_ group: FoodGroup, in groups: [String]?) -> [String] {
        var chosen = Set(groups ?? [])
        if !chosen.insert(group.rawValue).inserted { chosen.remove(group.rawValue) }
        return FoodGroup.allCases.map(\.rawValue).filter(chosen.contains)
    }
    static func pills(groups: [String]?, nutrition: NutritionValues, sizes: PortionValues) -> [Pill] {
        if groups == [] { return [.free] }
        return FoodGroup.allCases.compactMap { group in
            let shown = shown(used(group, groups: groups, nutrition: nutrition, sizes: sizes))
            return shown == "0" ? nil : .counted(group, shown)
        }
    }

    /// To the nearest half, as every count is shown.
    static func half(_ value: Double) -> Double { (value * 2).rounded() / 2 }
    /// The budget shown minus the count shown, so "3 of 5" always reads "2 left".
    static func gap(used: Double, budget: Double) -> Double { half(budget) - half(used) }
    static func isOver(used: Double, budget: Double?) -> Bool { budget.map { gap(used: used, budget: $0) < 0 } ?? false }

    /// "2 left" or "½ over"; nil for a group without a budget.
    static func caption(used: Double, budget: Double?) -> String? {
        guard let budget else { return nil }
        let gap = gap(used: used, budget: budget)
        return gap < 0 ? String(localized: "\(shown(gap)) over", comment: "Portions eaten past the day's budget for one food group, e.g. ½ over")
            : String(localized: "\(shown(gap)) left", comment: "Portions left in the day's budget for one food group, e.g. 2 left")
    }

    /// One VoiceOver sentence for a tile: "Fat portions, 3½ of 3, ½ over". The count follows the noun, so one and a half never need a plural.
    static func spoken(_ group: FoodGroup, used: Double, budget: Double?) -> String {
        guard let budget, let caption = caption(used: used, budget: budget) else { return "\(group.portionsTitle), \(shown(used))" }
        return String(localized: "\(group.portionsTitle), \(shown(used)) of \(shown(budget)), \(caption)", comment: "VoiceOver: a food group's portions, eaten of the budget, then what is left or over, e.g. Fat portions, 3½ of 3, ½ over")
    }

    /// The plan to draw a meal or card with: today's plan only for today's own records. Another day shows portions only
    /// where its own goal is at hand, and grams otherwise, never today's count.
    static func plan(_ plan: TrackingPlan?, forDay dayID: UUID?, activeDay: UUID?) -> TrackingPlan? {
        dayID != nil && dayID == activeDay ? plan : nil
    }

    /// To the nearest half: "0", "½", "1", "1½".
    static func shown(_ value: Double) -> String {
        guard value.isFinite else { return "0" }
        // Capped so a stored size from another build can never overflow the integer.
        let halves = Int((min(abs(value), 100_000) * 2).rounded()), whole = halves / 2
        if halves % 2 == 0 { return whole.formatted() }
        return whole == 0 ? "½" : "\u{2066}\(whole.formatted())½\u{2069}" // isolated, or Hebrew shows ½1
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
