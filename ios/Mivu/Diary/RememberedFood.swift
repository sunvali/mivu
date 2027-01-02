import Foundation

/// Calories the person asked Pip to use for one of their foods: bread is 80 kcal per slice, oat milk 45 kcal per 100 ml.
struct RememberedFood: Codable, Equatable, Sendable, Identifiable {
    static let maximumCount = 200
    var id = UUID()
    var name: String
    /// For one `unit`; for 100 of them when the unit is g or ml, as labels do.
    var kcal: Double
    var unit: String

    /// "150 kcal per 2 slices" is kept as 75 per slice, and any weight or volume as 100 g or 100 ml. Nil when the amount means nothing.
    init?(name: String, kcal: Double, per quantity: Double, unit: String) {
        let key = FoodUnit.key(unit)
        let base = ["mg", "kg"].contains(key) ? "g" : key == "l" ? "ml" : key
        guard quantity > 0, let scale = diaryUnitConversion(from: key, to: base) else { return nil }
        self.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        self.unit = FoodUnit.isKnown(unit) ? base : unit.trimmingCharacters(in: .whitespacesAndNewlines)
        self.kcal = kcal / quantity * scale * Self.amount(of: base)
        guard isValid else { return nil }
    }
    /// The value a food's own numbers stand for, such as 80 per slice for two slices with 160 kcal.
    init?(_ item: FoodItem) {
        guard let kcal = item.nutrition.kcal else { return nil }
        self.init(name: item.name, kcal: kcal, per: item.quantity, unit: item.unit)
    }

    var isValid: Bool {
        !FoodName.words(name).isEmpty && name.count <= 100 && !unit.isEmpty && unit.count <= 40 && kcal.isFinite && (0...10_000).contains(kcal)
    }
    /// What the calories are for: 100 g or ml, otherwise one.
    var amount: Double { Self.amount(of: unit) }
    private static func amount(of unit: String) -> Double { ["g", "ml"].contains(FoodUnit.key(unit)) ? 100 : 1 }
    /// "80 kcal per slice", "45 kcal per 100 ml".
    var valueText: String {
        let kcal = kcal.formatted(.number.precision(.fractionLength(kcal < 10 ? 0...1 : 0...0))), unit = FoodItem.shownUnit(unit)
        return amount == 100 ? String(localized: "\(kcal) kcal per 100 \(unit)", comment: "A remembered calorie value; the unit is g or ml")
            : String(localized: "\(kcal) kcal per \(unit)", comment: "A remembered calorie value; the unit is a serving such as slice or cup")
    }

    /// "Bread", "breads" and "slice of bread" are one food; any other word, as in "rye bread", makes another.
    func names(_ name: String) -> Bool { FoodName.words(self.name) == FoodName.words(name) }
    /// How many times the value counts for an amount of this food, or nil when its unit cannot be worked out from this one's.
    private func count(_ quantity: Double, _ unit: String) -> Double? {
        let from = FoodUnit.key(unit, of: name), to = FoodUnit.key(self.unit, of: name)
        return diaryUnitConversion(from: from, to: to).map { quantity / $0 / amount }
    }
    func measures(_ unit: String) -> Bool { count(1, unit) != nil }

    /// `item` with these calories, or nil when it is another food or an amount this value cannot count.
    func applied(to item: FoodItem) -> FoodItem? {
        guard names(item.name), item.quantity > 0, let count = count(item.quantity, item.unit) else { return nil }
        var applied = item
        let total = (kcal * count * 10).rounded() / 10
        // Protein, carbs and fat keep the estimate's proportions, so they add up to the new calories as they did to the old.
        applied.nutrition = item.nutrition.kcal.flatMap { $0 > 0 ? item.nutrition.scaled(by: total / $0) : nil } ?? NutritionValues()
        applied.nutrition.kcal = total
        applied.nutritionBasis = applied.nutrition.scaled(by: 1 / item.quantity)
        for nutrient in ["carbs", "protein", "fat"] { applied.nutrientSources[nutrient] = item.nutrientSources[nutrient] ?? item.provenance }
        applied.nutrientSources["kcal"] = .user
        applied.remembered = true
        return applied
    }

    /// Foods about to be logged, with the person's own calories. What `message` says, or a label in its photo, wins;
    /// a usual meal logged with one tap has no message.
    static func apply(_ foods: [RememberedFood], to items: [FoodItem], message: String? = nil) -> [FoodItem] {
        let said = message.map { numbers(in: $0, besidesAmountsOf: items) } ?? []
        func states(_ item: FoodItem) -> Bool {
            guard let kcal = item.nutrition.kcal, item.quantity > 0 else { return false }
            let each = kcal / item.quantity * amount(of: item.unit)
            return said.contains { abs($0.value - kcal) < 0.5 || abs($0.value - each) < 0.5 }
        }
        return items.map { item in
            // A copy of a food whose value was forgotten since keeps its calories, but they are nobody's standing value.
            var kept = item; kept.remembered = nil
            guard !states(item), message == nil || item.provenance != .confirmedLabel, let applied = foods.lazy.compactMap({ $0.applied(to: item) }).first else { return kept }
            guard items.count == 1, let number = said.first else { return applied }
            // They gave a number the model missed: it is the calories of one serving. For more servings nobody can tell each from all, so the estimate stays.
            guard said.count == 1, number.isCalories, item.quantity == 1,
                  var told = RememberedFood(name: item.name, kcal: number.value, per: 1, unit: item.unit)?.applied(to: item) else { return kept }
            told.remembered = nil; return told
        }
    }
    /// The numbers in a message that can be calories, so not amounts, times or percentages.
    /// `isCalories`: followed by "kcal", or by nothing, as in "this bread was 120".
    private static func numbers(in message: String, besidesAmountsOf items: [FoodItem]) -> [(value: Double, isCalories: Bool)] {
        var amounts = items.map(\.quantity)
        return message.replacing(/\d+[:\/]\d+/, with: " ").matches(of: /(\d{1,3}(?:,\d{3})+|\d+(?:[.,]\d+)?)\s*([\p{L}״"']*)(.?)/).compactMap { match in
            let word = String(match.2), next = match.3.first
            let text = match.1.contains(/,\d{3}/) ? match.1.replacing(",", with: "") : match.1.replacing(",", with: ".")
            guard let value = Double(text), next != "%" || !word.isEmpty else { return nil }
            if let index = amounts.firstIndex(of: value) { amounts.remove(at: index); return nil } // "120 g of bread" is an amount.
            let isNamed = word.contains(calorieWords)
            guard isNamed || (value > 24 && (!FoodUnit.isKnown(word) || FoodUnit.key(word) == "piece")) else { return nil } // "at 8", "30 g", but "120 each"
            return (value, isNamed || (word.isEmpty && next.map(\.isPunctuation) != false))
        }
    }
    /// The foods a message names, which are the only ones sent with it.
    static func mentioned(in message: String, _ foods: [RememberedFood]) -> [RememberedFood] {
        let words = Set(FoodName.words(message))
        return foods.filter { Set(FoodName.words($0.name)).isSubset(of: words) }
    }
    // shortcut: the shipped languages only; add a language's calorie words when it ships.
    static var calorieWords: Regex<Substring> { /kcal|(?:^|[^\p{L}])cals?\b|calor|ккал|калор|קלור|קק["״]?ל/.ignoresCase() }
}

/// The result of `get_remembered_foods`.
struct RememberedFoodList: Codable {
    var rememberedFoods: [RememberedFood]
    var basis = "kcal is for one unit, or for 100 when the unit is g or ml"
    var text: String {
        rememberedFoods.isEmpty ? String(localized: "I don’t remember calories for any food yet.")
            : rememberedFoods.map { "\($0.name): \($0.valueText)" }.sorted { $0.localizedStandardCompare($1) == .orderedAscending }.joined(separator: "\n")
    }
}

/// What `remember_food` and `forget_food` leave on their receipt, and the sentence that confirms it.
struct RememberedFoodResult: Codable {
    var remembered: RememberedFood? = nil
    var forgotten: RememberedFood? = nil
    var line: String? {
        remembered.map { String(localized: "From now on I’ll use **\($0.valueText)** for \($0.name).", comment: "Pip confirms a remembered calorie value, e.g. 80 kcal per slice, then the food name") }
            ?? forgotten.map { String(localized: "I no longer remember calories for \($0.name).") }
    }
}

extension DiaryProfile {
    /// Keeps one value for a food and a way of measuring it: bread can have one per slice and one per 100 g.
    mutating func remember(_ food: RememberedFood) {
        let others = (rememberedFoods ?? []).filter { $0.id != food.id && !($0.names(food.name) && $0.measures(food.unit)) }
        rememberedFoods = others + [food]
    }
    mutating func forget(_ isForgotten: (RememberedFood) -> Bool) {
        let kept = (rememberedFoods ?? []).filter { !isForgotten($0) }
        rememberedFoods = kept.isEmpty ? nil : kept
    }
}

/// One spelling per unit, so "slices", "rebanadas" and "פרוסה" count the same. Coach writes English units, a small on-device
/// model the person's own words.
enum FoodUnit {
    // shortcut: the units people log in the four shipped languages; an unknown unit only matches itself.
    private static let spellings: [String: [String]] = [
        "g": ["g", "gr", "gram", "gramme", "gramo", "г", "гр", "грамм", "ג", "גר", "גרם"],
        "kg": ["kg", "kilo", "kilogram", "kilogramo", "кг", "килограмм", "קג", "קילו", "קילוגרם"],
        "mg": ["mg", "milligram", "miligramo", "мг", "миллиграмм", "מג", "מיליגרם"],
        "ml": ["ml", "milliliter", "millilitre", "mililitro", "мл", "миллилитр", "מל", "מיליליטר"],
        "l": ["l", "liter", "litre", "litro", "л", "литр", "ליטר"],
        "tsp": ["tsp", "teaspoon", "cucharadita", "ч л", "чайная ложка", "כפית"],
        "tbsp": ["tbsp", "tablespoon", "cucharada", "ст л", "столовая ложка", "כף"],
        "slice": ["slice", "rebanada", "loncha", "ломтик", "פרוסה"],
        // An egg is "1 piece", "1 medium" or "1 egg" from one day to the next.
        "piece": ["piece", "whole", "item", "unit", "each", "medium", "pieza", "unidad", "mediano", "mediana", "штука", "шт", "кусок", "средний", "среднее", "יחידה", "חתיכה", "בינוני", "בינונית"],
        "cup": ["cup", "taza", "чашка", "כוס"],
        "glass": ["glass", "vaso", "стакан"],
        "serving": ["serving", "portion", "ración", "porción", "порция", "מנה"],
        "bowl": ["bowl", "tazón", "bol", "cuenco", "миска", "קערה"],
        "can": ["can", "lata", "банка", "פחית"],
        "bottle": ["bottle", "botella", "бутылка", "בקבוק"]
    ]
    private static let keys = Dictionary(spellings.flatMap { key, words in words.map { (FoodName.stems($0), key) } }, uniquingKeysWith: { first, _ in first })

    static func isKnown(_ unit: String) -> Bool { keys[FoodName.stems(unit)] != nil }
    /// `food` lets eggs counted in eggs be pieces.
    static func key(_ unit: String, of food: String? = nil) -> String {
        let stems = FoodName.stems(unit)
        if let key = keys[stems] { return key }
        if let food, let last = stems.last, FoodName.words(food).last == last { return "piece" }
        return stems.joined(separator: " ")
    }
}
