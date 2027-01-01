import Foundation

/// The picture of a food logged without a photo, found in its name on the phone: no connection, no model,
/// and the same name always gives the same picture. Decoration only: nothing here is stored, spoken or exported.
/// An unknown food has no emoji, so the screens show `neutral`, never a guess. The words live in `FoodEmojiWords`.
nonisolated enum FoodEmoji {
    static let neutral = "🍽️"

    /// The emoji of one food, as a person, Coach or a label would name it; nil when nothing fits.
    static func emoji(for name: String) -> String? {
        let found = pictures(in: name)
        // "Ham and cheese sandwich" is a sandwich; "Chicken and rice" is chicken.
        return (found.first { $0.rank == 3 } ?? found.first { $0.rank == 2 } ?? found.first)?.emoji
    }

    /// One or two emoji for a whole meal, following its row title: the meal's own name or note, else its first two foods.
    static func emojis(for meal: MealReadModel) -> [String] {
        let named = meal.items.count > 1 && meal.title?.names(meal.items) == true
        let titled = meal.items.isEmpty || named ? pictures(in: meal.displayTitle) : []
        // "Eggs, salt and toast" shows the eggs and the toast.
        let foods = titled.contains { $0.rank > 1 } ? titled.filter { $0.rank > 1 } : titled
        let found = foods.isEmpty ? meal.items.prefix(2).compactMap { emoji(for: $0.name) } : foods.map(\.emoji)
        return found.reduce(into: []) { if $0.count < 2, !$0.contains($1) { $0.append($1) } }
    }

    /// What a word says about the food. A form ("soup") beats its ingredient ("chicken soup"), and a side word
    /// ("lemon", "sauce", "schnitzel") gives way to the real food beside it ("corn schnitzel"). A lone word counts only when nothing else does.
    enum Kind: Int { case lone, side, food, form }
    struct Word {
        let emoji: String, kind: Kind
        /// The phrase; a last "*" matches any ending.
        let pattern: [Substring]
    }

    private struct Match { let word: Word, linked: Bool }

    /// The picture of each food named in the text, in order. Rank 3 is a dish or drink, 2 a food, 1 a seasoning or a side.
    private static func pictures(in text: String) -> [(emoji: String, rank: Int)] {
        let tokens = tokens(String(text.prefix(200))) // a waiting note can be very long
        // "Alcohol-free beer" and "בירה ללא אלכוהול" are soft drinks.
        let soft = text.contains("0.0") || text.contains("0,0") || tokens.contains { token in FoodEmojiWords.alcoholFree.contains { token.hasPrefix($0) } }
        let plant = tokens.contains { token in FoodEmojiWords.plantBased.contains { $0.last == "*" ? token.hasPrefix($0.dropLast()) : token == $0 } }
        let eggFree = tokens.contains { token in FoodEmojiWords.eggFree.contains { token.hasPrefix($0) } }
        var groups: [[Match]] = [[]], linked = false, skipping = false, index = 0
        func startGroup() { groups.append([]); linked = false; skipping = false }
        while index < tokens.count {
            let token = tokens[index]
            if let (word, length) = word(at: index, in: tokens) {
                if !skipping, !word.emoji.isEmpty { groups[groups.count - 1].append(Match(word: word, linked: linked)) }
                index += length; continue
            }
            index += 1
            if token == "|" || FoodEmojiWords.and.contains(token) { startGroup() }
            // What follows "with", "without", "in" or "instead of" is not the food itself.
            else if FoodEmojiWords.with.contains(token) { skipping = true }
            else if FoodEmojiWords.in.contains(token) { skipping = skipping || groups.contains { !$0.isEmpty } }
            else if FoodEmojiWords.of.contains(token) { linked = linked || index < 2 || !FoodEmojiWords.measures.contains(tokens[index - 2]) }
            else if token.first == "ו", token.count > 2 {
                // Hebrew writes "and" onto the next word: "ביצים וטוסט".
                let rest = [token.dropFirst()] + tokens[index...]
                guard let (word, length) = word(at: 0, in: rest) else { continue }
                startGroup()
                if !word.emoji.isEmpty { groups[groups.count - 1].append(Match(word: word, linked: linked)) }
                index += length - 1
            } else if token.first == "מ", token.count > 3, let (word, length) = word(at: 0, in: [token.dropFirst()] + tokens[index...]) {
                // And "made of": "קציצות מעדשים".
                if !skipping, !word.emoji.isEmpty { groups[groups.count - 1].append(Match(word: word, linked: true)) }
                index += length - 1
            }
        }
        // English and Russian name the food last ("tomato soup"), Hebrew first ("מרק עגבניות").
        let firstWins = text.unicodeScalars.contains { (0x0590...0x05FF).contains($0.value) }
        return groups.compactMap { matches in
            let direct = matches.contains { !$0.linked } ? matches.filter { !$0.linked } : matches
            guard let kind = direct.map(\.word.kind.rawValue).max() else { return nil }
            let best = direct.filter { $0.word.kind.rawValue == kind }
            guard let word = (firstWins ? best.first : best.last)?.word else { return nil }
            // "Grisines de aceite": an unknown food is not its oil.
            if word.kind == .side, matches.allSatisfy(\.linked), !FoodEmojiWords.meaty.contains(word.emoji) { return nil }
            var emoji = word.emoji
            if soft, FoodEmojiWords.alcoholic.contains(emoji) { emoji = "🥤" }
            else if eggFree, FoodEmojiWords.eggs.contains(emoji) { emoji = "🌱" }
            else if FoodEmojiWords.meaty.contains(emoji) {
                // "Black bean burger", "קציצות מעדשים", "котлеты из чечевицы".
                let other = matches.map(\.word).first { word.kind == .side ? $0.kind == .food : FoodEmojiWords.meatForms.contains(emoji) && FoodEmojiWords.replacesMeat.contains($0.emoji) }
                emoji = plant ? "🌱" : other?.emoji ?? emoji
            }
            let isFood = word.kind == .food || FoodEmojiWords.meaty.contains(word.emoji)
            return (emoji, word.kind == .form ? 3 : isFood ? 2 : 1)
        }
    }

    /// Words without case, accents or apostrophes; "|" stands where a comma or a bracket splits the name.
    private static func tokens(_ text: String) -> [Substring] {
        var result = "", plain = text
        plain.removeAll { "'’‘׳\"״”“".contains($0) }
        for character in plain.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil) {
            if character.isLetter || character.isNumber { result.append(character) }
            else if character == "&" { result += " and " }
            else if character == "%" || character == "." || character == "-" || character.isWhitespace && !character.isNewline { result += " " }
            else { result += " | " }
        }
        result = result.replacing("meat free", with: "meatless").replacing("plant based", with: "plantbased")
        let words = result.split(separator: " ")
        // "Gluten free bread", "bacon flavored chips", "no salt crackers": that word is not the food.
        return words.indices.filter { index in
            let word = words[index], next = index + 1 < words.count ? words[index + 1] : "", previous = index > 0 ? words[index - 1] : ""
            if FoodEmojiWords.alcoholFree.contains(where: { word.hasPrefix($0) }) { return true }
            return !["free", "flavor", "flavored", "flavoured", "no"].contains(word) && !["free", "flavor", "flavored", "flavoured"].contains(next) && previous != "no"
        }.map { words[$0] }
    }

    /// The longest known phrase that starts here.
    private static func word(at index: Int, in tokens: [Substring]) -> (Word, Int)? {
        let token = tokens[index]
        var candidates = table[String(token), default: []]
        // Latin plurals: "eggs", "tomatoes", "limones".
        for ending in ["s", "es"] where token.count > ending.count + 2 && token.hasSuffix(ending) { candidates += table[String(token.dropLast(ending.count)), default: []] }
        for length in 2...max(2, token.count) where length <= token.count { candidates += table[token.prefix(length) + "*", default: []] }
        // The definite article: "הביצים".
        if candidates.isEmpty, token.first == "ה", token.count > 3 { candidates = table[String(token.dropFirst()), default: []] }
        return candidates.filter { word in
            index + word.pattern.count <= tokens.count && zip(word.pattern.dropFirst(), tokens[(index + 1)...]).allSatisfy(matches)
        }.max { ($0.pattern.count, $0.pattern.joined().count) < ($1.pattern.count, $1.pattern.joined().count) }.map { ($0, $0.pattern.count) }
    }
    private static func matches(_ pattern: Substring, _ token: Substring) -> Bool {
        pattern.last == "*" ? token.hasPrefix(pattern.dropLast()) : token == pattern || token == pattern + "s" || token == pattern + "es"
    }

    /// Every phrase by its first word.
    private static let table: [String: [Word]] = FoodEmojiWords.all.reduce(into: [:]) { table, entry in
        let folded = entry.words.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
        for phrase in folded.split(whereSeparator: { $0 == "," || $0.isNewline }) {
            let pattern = phrase.split(separator: " ")
            guard let first = pattern.first else { continue }
            table[String(first), default: []].append(Word(emoji: entry.emoji, kind: entry.kind, pattern: pattern))
            // Russian turns pairs around freely: "масло сливочное", "сливочное масло".
            if pattern.count == 2, let letter = first.unicodeScalars.first, (0x0400...0x04FF).contains(letter.value) {
                table[String(pattern[1]), default: []].append(Word(emoji: entry.emoji, kind: entry.kind, pattern: pattern.reversed()))
            }
        }
    }
}
