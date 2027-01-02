import Foundation

/// A food's name as comparable words: "Breads", "bread" and "a slice of bread" are one food, "rye bread" is another.
/// shortcut: rough word endings for the four languages Mivu ships, not a dictionary; add a language's endings when it ships.
enum FoodName {
    /// Words that say how much or join other words, never which food.
    private static let small = Set("""
        a an the of with and slice piece cup glass bowl serving portion
        de del con y el la un una rebanada pieza taza vaso porcion racion
        של עם פרוסה חתיכה כוס קערה מנה
        с со и из ломтик кусок кусочек чашка стакан порция
        """.split(whereSeparator: \.isWhitespace).map { stem(String($0)) })
    // Longest first; й is already и here, because names are compared without accents.
    private static let russianEndings = ["ого", "его", "ому", "ему", "ыми", "ими", "ами", "ями", "ая", "яя", "ое", "ее", "ые", "ие", "ыи", "ии", "ои", "еи",
                                         "ых", "их", "ов", "ев", "ом", "ем", "ам", "ям", "ах", "ях"]

    static func words(_ name: String) -> [String] {
        let all = stems(name)
        // "Cup noodles" are a food, "a cup of noodles" an amount.
        let telling = all.enumerated().filter { !small.contains($1) || ($0 == 0 && ["cup", "bowl", "glass"].contains($1) && all.count > 1 && !small.contains(all[1])) }.map(\.element)
        // A leading count ("2 slices of bread") is an amount; a number elsewhere ("milk 3%") tells foods apart.
        let named = Array(telling.drop { $0.allSatisfy(\.isNumber) })
        return named.isEmpty ? all : named
    }
    /// Every word, also those that only say how much.
    static func stems(_ text: String) -> [String] {
        // "3% milk" and "milk 3%" are one food, "1% milk" another.
        let percents = text.matches(of: /(\d+)(?:[.,](\d+))?\s*%/).map { "\(Double("\($0.1).\($0.2 ?? "0")") ?? 0)%" }.sorted()
        let text = text.replacing(/\d+(?:[.,]\d+)?\s*%/, with: " ")
        // "(30 g)" says how much, "(skim)" which food.
        let plain = text.replacing(/\(([^)]*)\)/) { match in
            stems(String(match.1)).allSatisfy { $0.allSatisfy(\.isNumber) || small.contains($0) || FoodUnit.isKnown($0) } ? " " : " \(match.1) "
        }.filter { !"'’׳״\"".contains($0) }
        return (plain.contains(where: \.isLetter) ? plain : text).folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil)
            .split { !$0.isLetter && !$0.isNumber }.map { stem(String($0)) } + percents
    }

    private static func stem(_ word: String) -> String {
        var word = word
        guard let first = word.unicodeScalars.first(where: { $0.properties.isAlphabetic }) else { return word }
        switch first.value {
        case 0x0590...0x05FF:
            word = String(word.map { ["ם": "מ", "ן": "נ", "ץ": "צ", "ף": "פ", "ך": "כ"][$0] ?? $0 }).replacing("יי", with: "י")
            if word.count >= 4, word.hasSuffix("ימ") || word.hasSuffix("ות") { return String(word.dropLast(2)) }
            if word.count >= 3, word.hasSuffix("ה") { return String(word.dropLast()) }
            return word.count >= 4 && word.hasSuffix("ת") ? String(word.dropLast()) : word
        case 0x0400...0x04FF:
            if let ending = russianEndings.first(where: word.hasSuffix), word.count - ending.count >= 3 { word.removeLast(ending.count) }
            else if word.count >= 3, let last = word.last, "аяоеыиуюь".contains(last) { word.removeLast() }
            // булочек and булочки, огурец and огурцы: the vowel before the last letter comes and goes.
            if word.count >= 5, ["ек", "ок", "ец"].contains(where: word.hasSuffix) { word.remove(at: word.index(word.endIndex, offsetBy: -2)) }
            return word
        default:
            if word.count > 3, word.hasSuffix("s"), !word.hasSuffix("ss") { word.removeLast() }
            if word.count > 3, word.hasSuffix("e") { word.removeLast() }
            // berry and berries, nuez and nueces, loaf and loaves.
            if word.count > 2, let last = word.last, let other = (["y": "i", "z": "c", "f": "v"] as [Character: Character])[last] { word.removeLast(); word.append(other) }
            return word
        }
    }
}
