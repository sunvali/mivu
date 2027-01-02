import Foundation

/// Asking the on-device Coach about remembered foods: "remember my oat milk is 45 kcal per 100 ml", "forget my bread",
/// "what do you remember?". The app reads these itself, because the small model logs them as meals or invents the numbers.
enum LocalMemoryRequest: Equatable {
    case list
    case remember(RememberedFood)
    /// Asks to remember, but not what: which food, how many calories or for how much is missing.
    case unclear
    case forget(String)

    // shortcut: fixed wordings in the four shipped languages; anything else goes on to the model. Add a language's when it ships.
    static func read(_ message: String) -> LocalMemoryRequest? {
        let text = message.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: ".!¿?"))
            .replacing(/^(?:pip|פיפ|пип)[\s,:]+/.ignoresCase(), with: "").replacing(/^(?:please|por favor|пожалуйста|בבקשה)[\s,]+/.ignoresCase(), with: "")
        if text.contains(/^(?:what|which)\b[^?.!,]*\b(?:you|pip)\s+remember|^(?:qué|que|cuáles)\b[^?.!,]*\brecuerdas|^(?:что|какие)(?=\s)[^?.!,]*(?:помнишь|запомнил)|^(?:מה|אילו|איזה)\s[^?.!,]*(?:אתה|את|פיפ)\s+(?:זוכר|זכרת)/.ignoresCase()) { return .list }
        if let match = text.firstMatch(of: /^(?:forget|stop remembering|olvida|забудьте|забудь|תשכחי|תשכח|שכחי|שכח)(?:\s+(?:about|lo de|про|о|על))?\s+(.+)$/.ignoresCase()) {
            let name = food(String(match.1).replacing(/\s+(?:value|calories|kcal)$/.ignoresCase(), with: ""))
            // "Forget it" and "forget breakfast" are about the chat or a meal.
            return name.contains(/^(?:it|this|that|everything|last\b.*|(?:\w+ )?(?:breakfast|lunch|dinner|snack|meal)|eso|todo|desayuno|almuerzo|cena|[uú]ltim.*|это|вс[её]|завтрак|обед|ужин|последн.*|זה|הכל|ארוחה|ארוחת.*|הארוחה.*)$/.ignoresCase()) ? nil : .forget(name)
        }
        guard let match = text.firstMatch(of: /^(?:remember|recuerda|запомните|запомни|תזכרי|תזכור|זכרי|זכור)\s*([:,])?\s*(?:that\b|que\b|что(?=\s))?\s*(?!\s*(?:to\b|añadir|agregar|anotar|registrar|добавить|записать|להוסיף|לרשום))(.+)$/.ignoresCase()) else { return nil }
        // "תזכור שלחם" joins the "that" to the food.
        let rest = match.1 == nil ? String(match.2).replacing(/^ש(?=\p{Hebrew}{2})/, with: "") : String(match.2)
        guard let value = value(in: rest), let kcal = value.kcal, !value.name.isEmpty else {
            return rest.contains(RememberedFood.calorieWords) ? .unclear : nil
        }
        // "A slice of bread is 80 kcal" and "a banana is 105 kcal" name their amount before the calories.
        let unit = value.unit ?? FoodName.stems(value.name).first(where: { FoodUnit.isKnown($0) }) ?? (value.name.contains(/^(?:an?|one|una?)\s/.ignoresCase()) ? "piece" : nil)
        guard let unit, FoodUnit.isKnown(unit), let food = RememberedFood(name: food(value.name), kcal: kcal, per: value.quantity, unit: unit) else { return .unclear }
        return .remember(food)
    }

    /// "bread is 80 kcal per slice", "pan: 80 calorías por rebanada", "хлеб 80 ккал на ломтик", "לחם 80 קלוריות לפרוסה".
    private static func value(in text: String) -> (name: String, kcal: Double?, quantity: Double, unit: String?)? {
        let pattern = /^(.*?)[\s:=,–-]*(\d+(?:[.,]\d+)?)\s*(?:kcal|cals?|calor\p{L}*|ккал|калор\p{L}*|קלור\p{L}*|קק["״]?ל)(?![\p{L}])\s*(.*)$/.ignoresCase()
        guard let match = text.firstMatch(of: pattern) else { return nil }
        func number(_ text: Substring) -> Double? { Double(text.replacingOccurrences(of: ",", with: ".")) }
        let name = String(match.1).replacing(/(?:^|\s+)(?:is|are|has|have|es|son|tiene|tienen|это|הוא|היא|הם|הן|זה|יש בו|יש בה)$/.ignoresCase(), with: "")
        let amount = String(match.3).replacing(/^(?:\/\s*|(?:per|for|in|an?|each|every|por|cada|en|una?|la|el|на|за|в|для|לכל|בכל)(?=[\s\d])\s*)+/.ignoresCase(), with: "")
            .replacing(/^[לב]-?\s*(?=\d)/, with: "")
        guard !amount.isEmpty else { return (name, number(match.2), 1, nil) }
        guard let parts = amount.firstMatch(of: /^(\d+(?:[.,]\d+)?)?\s*(\D+)$/) else { return nil }
        var unit = String(parts.2).trimmingCharacters(in: .whitespaces)
        // "לפרוסה" and "בכוס" carry the "per" as their first letter.
        if !FoodUnit.isKnown(unit), ["ל", "ב"].contains(unit.prefix(1)), FoodUnit.isKnown(String(unit.dropFirst())) { unit.removeFirst() }
        return (name, number(match.2), parts.1.flatMap(number) ?? 1, unit)
    }
    /// The food alone: "my bread" and "חלב שיבולת שועל שלי" are bread and oat milk.
    private static func food(_ text: String) -> String {
        text.replacing(/^את\s+ה?(?=\p{Hebrew}{2})/, with: "").replacing(/^(?:(?:my|the|an?|mis?|el|la|los|las|мо[йяёеи]|мою|у меня)\s+)+/.ignoresCase(), with: "").replacing(/\s+של[יי]?(?=$)/, with: "")
            .replacing(/^(?:(?:an?|one)\s+)?(?:slices?|pieces?|cups?|servings?)\s+of\s+/.ignoresCase(), with: "").trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
