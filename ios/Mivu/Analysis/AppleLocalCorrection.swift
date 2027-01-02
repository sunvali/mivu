import Foundation
import FoundationModels

/// Correcting one saved food on-device. Measured: the model copies or invents totals but names the stated number and
/// unit reliably, so it reads only those and the app does the rest. Anything unclear changes nothing.
@available(iOS 27.0, *)
extension AppleInference {
    @Generable struct LocalFix {
        @Generable enum Change { case total, more, share, remove, differentFood, unclear }
        @Guide(description: "total: it states the amount really eaten. more: it adds to the saved amount and says so, like another one. share: only part of the saved amount was eaten. remove: it asks to delete the food or says the person did not eat it. differentFood: it names another food, kind or ingredient. unclear: a question, a complaint or a size, without an amount.")
        var change: Change
        @Guide(description: "The number the message states, also when written as a word. 0 when it states none.")
        var number: Double
        @Guide(description: "The unit the message names. Empty when it names none.")
        var unit: String
    }

    struct FoodCorrection: Equatable {
        var quantity: Double? = nil
        var unit: String? = nil
        var kcal: Double? = nil
        var removes = false
    }

    /// The words of a food's name, without the small ones any sentence has.
    static func nameWords(_ text: String) -> Set<String> {
        NutritionTable.words(text).subtracting(["and", "with", "the", "for", "from", "con", "sin", "del", "las", "los", "una"])
    }

    /// What `message` changes about `item`, or nil when it states nothing this food can take or names another of the meal's foods.
    static func correction(of item: FoodItem, among foods: [FoodItem] = [], message: String, read: (FoodItem, String) async throws -> LocalFix) async throws -> FoodCorrection? {
        var rest = message
        // "About the Toast from Tue 22 Dec: " only names the food, and its date must not read as an amount.
        if let name = rest.range(of: item.name), let end = rest[name.upperBound...].range(of: ": ") { rest = String(rest[end.upperBound...]) }
        let said = nameWords(rest).subtracting(nameWords(item.name))
        guard foods.allSatisfy({ nameWords($0.name).isDisjoint(with: said) }) else { return nil }
        if rest.contains(leftover) || rest.contains(wholeShareLeft) { return eatenShare(of: item, leaving: rest).map { FoodCorrection(quantity: item.quantity * $0) } }
        let unnamed = rest.replacing(item.name, with: "")
        guard !unnamed.contains(lessWords), !offersAChoice(unnamed) else { return nil }
        func numbers(_ text: String) -> [Double] { CoachReplyCheck.numbers(in: text).map { NSDecimalNumber(decimal: $0).doubleValue } }

        // shortcut: calorie, per-serving and nutrient words cover the shipped languages; add a language's words when it ships.
        var kcal: Double?
        if rest.contains(/kcal|(?:^|[^\p{L}])cals?\b|calor|ккал|калор|קלור|קק["״]ל/.ignoresCase()) {
            // "Bread is 80 kcal per slice", and nothing else, gives the total for any number of slices.
            if let each = LocalMemoryRequest.value(in: rest), let value = each.kcal, let unit = each.unit,
               Set(FoodName.words(each.name)).isSubset(of: FoodName.words(item.name) + FoodName.stems("it is its it’s was should be my this")),
               let total = RememberedFood(name: item.name, kcal: value, per: each.quantity, unit: unit)?.applied(to: item)?.nutrition.kcal {
                return total == item.nutrition.kcal ? nil : FoodCorrection(kcal: total)
            }
            // Otherwise "80 kcal per slice", "per 100 g" or "add 50 kcal" is not the food's total.
            guard !rest.contains(/\b(?:per|each|apiece|cada|por|за|add|another|otras?|ещё|еще)\b|кажд|добав|לכל|כל אח|עוד|תוסיף/.ignoresCase()) else { return nil }
            let stated = rest.matches(of: /\d[\d.,]*\s*(?:kcal|cals?\b|calor|ккал|калор|קלור|קק["״]ל)\p{L}*/.ignoresCase())
            // "calories: 160" states it too, but in "the calories are wrong, I only had 1 slice" the number is something else.
            let labelled = rest.matches(of: /(?:kcal|cals?|calor\p{L}*|ккал|калор\p{L}*|קלור\p{L}*|קק["״]ל)(?:\s*[:=]|\s+(?:to|is|are|was|were|should|be|about|around|a|es|son|eran|unas|около|было|это|הן|היו)\b|\s+ל-?)*\s*\d[\d.,]*(?![\d.,]*\d|\s*\p{L})/.ignoresCase())
            guard let phrase = stated.first.map({ String($0.output) }) ?? labelled.first.map({ String($0.output) }), labelled.count < 2 else { return nil }
            let values = numbers(String(phrase.drop { !$0.isNumber })) // "ל-160" is no minus.
            guard stated.count < 2, values.count == 1 else { return nil }
            kcal = values[0]
            rest = rest.replacing(phrase, with: "")
        }
        let nutrientWords = /protein|proteína|carb|\bfat\b|grasa|белк|белок|углевод|жир|חלבון|פחמימ|שומן/.ignoresCase()
        guard !rest.replacing(item.name, with: "").contains(nutrientWords) else { return nil }

        // Calories alone need no amount: "it's about 160 kcal" would make the model invent one.
        var result = FoodCorrection(kcal: kcal)
        if kcal == nil || !numbers(rest).isEmpty || names(item.unit, in: rest) {
            guard let amount = try await amount(of: item, in: rest, totalOnly: kcal != nil, numbers: numbers(rest), read: read) else { return nil }
            if amount.removes { return kcal == nil ? amount : nil }
            result.quantity = amount.quantity; result.unit = amount.unit
        }
        if result.unit == nil, result.quantity == item.quantity { result.quantity = nil }
        if result.kcal == item.nutrition.kcal { result.kcal = nil }
        return result == FoodCorrection() ? nil : result
    }

    private static func amount(of item: FoodItem, in message: String, totalOnly: Bool, numbers: [Double],
                               read: (FoodItem, String) async throws -> LocalFix) async throws -> FoodCorrection? {
        var fix = try await read(item, message)
        let named = names(fix.unit, in: message), same = unitKey(fix.unit) == unitKey(item.unit) || countsItself(item, as: fix.unit)
        let nameWords = NutritionTable.words(item.name)
        if fix.change == .remove {
            // "Remove one slice" of three, or another food in its place, does not remove this one.
            guard !replaces(Self.nameWords(item.name), in: message), removedAmounts(of: item, in: message, numbers: numbers).allSatisfy({ $0 == item.quantity }) else { return nil }
            // "It was rye bread" reads as remove, with the other food as its unit.
            return named && !same && nameWords.isDisjoint(with: NutritionTable.words(fix.unit)) ? nil : FoodCorrection(removes: true)
        }
        guard ![.differentFood, .unclear].contains(fix.change), fix.number.isFinite, fix.number > 0, !message.contains(removalWords), !message.contains(uneatenWords) else { return nil }
        // Measured: "I ate another egg" reads as one egg in total.
        if fix.change == .total, message.contains(anotherWords) {
            guard !message.contains(/\b(?:no|not|не)\b|n['’]t\b|\bלא\b/.ignoresCase()) else { return nil }
            fix.change = .more
        }
        // A number written in digits must be one the message states.
        let fractions = message.matches(of: /(\d+)\s*\/\s*(\d+)/).compactMap { match in Double(match.1).flatMap { top in Double(match.2).map { top / $0 } } }
        let stated = numbers + fractions
        guard stated.isEmpty ? saysNumber(fix.number, in: message) || fix.change == .more && fix.number == 1 : stated.contains(where: { abs($0 - fix.number) < 0.01 }) else { return nil }

        let converts = !same && diaryUnitConversion(from: item.unit, to: fix.unit) != nil
        guard same || converts || !named else { return nil } // "One cup" of a food saved in slices has no known size.
        let unit = converts ? fix.unit : nil
        if fix.change == .share, !named { return fix.number < 1 ? FoodCorrection(quantity: item.quantity * fix.number) : nil }
        // Grams and millilitres are always written out; without them the number is invented.
        guard !stated.isEmpty || named || diaryUnitConversion(from: item.unit, to: "g") ?? diaryUnitConversion(from: item.unit, to: "ml") == nil else { return nil }
        if fix.change == .more {
            // "Add cheese" is not more of this food; with calories it is unclear whether they cover the whole or the extra.
            guard !totalOnly, unit == nil, named || !nameWords.isDisjoint(with: NutritionTable.words(message)) else { return nil }
            return FoodCorrection(quantity: item.quantity + fix.number)
        }
        return FoodCorrection(quantity: fix.number, unit: unit)
    }

    // MARK: Wording the model misreads, in the shipped languages; add a language's words when it ships.

    private static var leftover: Regex<Substring> { /\b(?:left|leftovers?|uneaten|dej[eéoó]|sobr(?:a|an|ó|o|aron)|qued(?:a|an|ó|o|aron)|оставил\p{L}*|остал\p{L}*|недоел\p{L}*|השארתי|השארנו|נשאר\p{L}*|נותר\p{L}*)\b/.ignoresCase() }
    /// "I left a quarter", "no comí la mitad": a share of the whole food, and what that share is of.
    private static var wholeShareLeft: Regex<(Substring, share: Substring, rest: Substring)> { /^\s*(?:(?:i|i['’]ve|i have|me|я|אני)\s+)?(?:left|didn['’]?t (?:eat|finish)|did not (?:eat|finish)|dej[eé]|sobró|quedó|no (?:me )?(?:comí|terminé)|оставила?|осталась|осталось|не (?:съел|доел)а?|недоела?|השארתי|נשאר|נשארה|לא (?:אכלתי|סיימתי|גמרתי))\s+(?:(?:a|one|un|una|la|el)\s+)?(?<share>three[ -]quarters|3\/4|¾|tres cuartos|tres cuartas partes|три четверти|שלושה רבעים|שלושת רבעי|quarter|1\/4|¼|cuarto|cuarta parte|четверть|רבע|half|1\/2|½|mitad|половину|половина|חצי|מחצית)(?![\p{L}\d\/])(?<rest>.*)$/.ignoresCase() }
    private static var fractionWords: Regex<Substring> { /\b(?:half|quarters?|thirds?|medi[ao]|mitad|cuart[ao]s?|terci[ao]s?|половин\p{L}*|полтор\p{L}*|четверт\p{L}*|трет\p{L}*)\b|חצי|מחצית|רבע|שליש/.ignoresCase() }
    private static var lessWords: Regex<Substring> { /\b(?:less|fewer|minus|menos|меньше|поменьше|минус|פחות|מינוס)\b/.ignoresCase() }
    private static var removalWords: Regex<Substring> { /\b(?:remove|delete|take (?:\S+ )?(?:off|away)|quit[ae]|elimina|borra|убери|убрать|удали|удалить|תוריד\p{L}*|הורד|תסיר\p{L}*|הסר|תמחק\p{L}*|מחק)\b/.ignoresCase() }
    /// "I skipped one slice" is not one slice in total.
    private static var uneatenWords: Regex<Substring> { /\b(?:(?:didn['’]?t|did not|never) (?:eat|ate|finish|have|had)|skip(?:ped)?|gave|threw|wasted|no (?:me )?(?:com[ií]|terminé)|me salté|tiré|regalé|не (?:съел|доел|ел)а?|пропустила?|выбросила?|отдала?|לא (?:אכלתי|סיימתי|גמרתי)|דילגתי|ויתרתי|זרקתי|נתתי)\b/.ignoresCase() }
    /// "I just had", "только что" and "רק עכשיו" mean a moment ago, not an amount.
    private static var onlyWords: Regex<Substring> { /\b(?:only|just(?=\s+(?:(?:an?|one|two|three|half)\b|\d))|s[oó]lo|solamente|только(?!\s+что)|лишь|רק(?!\s+(?:עכשיו|הרגע)))\b/.ignoresCase() }
    private static var anotherWords: Regex<Substring> { /\b(?:another|otr[oa]s?|ещё|еще|עוד)\b(?!\s+(?:vez|раз|פעם))/.ignoresCase() }

    /// Whether `message` is only about a share of the whole food that was left.
    static func saysWhatWasLeft(_ message: String) -> Bool { message.contains(wholeShareLeft) }

    /// Whether `message` is only about how much of the `saved` words was eaten ("only one slice"), with no other food among those `read` in it.
    static func saysOnlySome(of saved: Set<String>, in message: String, read: [String]) -> Bool {
        message.contains(onlyWords) && !saved.isDisjoint(with: NutritionTable.words(message)) && read.allSatisfy { NutritionTable.words($0).isSubset(of: saved) }
    }

    /// The share eaten when `message` leaves a share of all of it. "A quarter of a slice" is another amount.
    private static func eatenShare(of item: FoodItem, leaving message: String) -> Double? {
        guard let match = message.firstMatch(of: wholeShareLeft) else { return nil }
        let rest = String(match.rest)
        guard nameWords(rest).isSubset(of: nameWords(item.name)), !rest.contains(where: \.isNumber), !names(item.unit, in: rest),
              item.quantity == 1 || rest.isEmpty || !countsItself(item, as: rest) else { return nil }
        let share = match.share
        return share.contains(/3|¾|three|tres|три|שלוש/.ignoresCase()) ? 0.25 : share.contains(/4|¼|quarter|cuart|четверт|רבע/.ignoresCase()) ? 0.75 : 0.5
    }

    private static func spelledNumber(_ word: some StringProtocol) -> Double? {
        let formatter = NumberFormatter(); formatter.numberStyle = .spellOut
        return ["en", "es", "he", "ru"].lazy.compactMap { formatter.locale = Locale(identifier: $0); return formatter.number(from: word.lowercased())?.doubleValue }.first
    }

    /// "2 or 3 slices", "2-3", "two to three": no one amount.
    private static func offersAChoice(_ message: String) -> Bool {
        if message.contains(/\b(?:or(?!\s+so\b)|o|или|או|between|entre|между|בין)\b/.ignoresCase()) { return true }
        // "Change it from 2 to 3" says which one.
        if message.contains(changeWords) { return false }
        return message.matches(of: /([\p{L}\d.,]+)(?:\s*[-–—]\s*|\s+(?:to|a|до|עד)\s+)([\p{L}\d.,]+)/.ignoresCase()).contains { match in
            [match.1, match.2].allSatisfy { Double($0) != nil || spelledNumber($0) != nil } && spelledNumber(match.0) == nil // "twenty-five"
        }
    }

    /// The amounts a removal names: its numbers, and one for "a slice" or a bare "slice". "This one" is no amount.
    private static func removedAmounts(of item: FoodItem, in message: String, numbers: [Double]) -> [Double] {
        let words = message.replacing(/\b(?:this|that|the) one\b/.ignoresCase(), with: "").split { !$0.isLetter }.map(String.init)
        let amounts = numbers + words.compactMap { spelledNumber($0) }
        let unitIsTheFood = NutritionTable.words(item.name).contains(unitKey(item.unit)), article = zip(words, words.dropFirst()).contains { first, next in
            ["a", "an"].contains(first.lowercased()) && (unitKey(next) == unitKey(item.unit) || !NutritionTable.words(next).isDisjoint(with: NutritionTable.words(item.name)))
        }
        return amounts.isEmpty && (article || !unitIsTheFood && names(item.unit, in: message)) ? [1] : amounts
    }

    private static var changeWords: Regex<Substring> { /\b(?:chang\p{L}*|replace\p{L}*|swap\p{L}*|cambi\p{L}*|reemplaz\p{L}*|измени\p{L}*|замени\p{L}*|поменя\p{L}*|שנה|תשנה|תשני|לשנות|תחליף|תחליפי|להחליף)\b/.ignoresCase() }

    /// Whether `message` puts another food in the place of one with these name words: "it was rye bread", "rye bread, not toast".
    static func replaces(_ names: Set<String>, in message: String) -> Bool {
        if message.contains(changeWords) { return true }
        let opening = /^\s*(?:(?:no|not|sorry|oops|actually|perdón|en realidad|нет|ой|на самом деле|לא|סליחה|בעצם)[\s,.]+)*(?:it was|it's|that was|they were|those were|i meant|era|eran|fue|quise decir|quería decir|это был[аио]?|я имела? в виду|זה היה|זו הייתה|זאת הייתה|אלה היו|התכוונתי)\b/.ignoresCase()
        // "That was a mistake, delete it" puts nothing in its place.
        if message.contains(opening) || message.contains(/^\s*(?:no|нет|לא)\s*,/.ignoresCase()) { return !message.contains(removalWords) && !message.contains(/mistake|error|ошибк|טעות/.ignoresCase()) }
        return message.matches(of: /\b(?:not|no|instead of|en vez de|en lugar de|не|вместо|לא|ולא|במקום)\s+(?:(?:the|a|el|la|un|una)\s+)?(\p{L}+)/.ignoresCase()).contains { match in
            names.contains { $0.commonPrefix(with: match.1.lowercased()).count >= max(3, $0.count - 2) }
        }
    }

    /// Whether a whole number is written as a word ("one", "una", "три", "שלוש"), so "add cheese" is not one slice.
    /// Two letters are enough: number words change their endings in these languages.
    /// shortcut: the shipped languages only; add a language's code when it ships.
    private static func saysNumber(_ number: Double, in message: String) -> Bool {
        guard number.rounded() == number else { return message.contains(fractionWords) }
        let tokens = message.lowercased().split { !$0.isLetter }
        if number == 1, tokens.contains(where: { ["a", "an"].contains($0) }) { return true }
        let formatter = NumberFormatter(); formatter.numberStyle = .spellOut
        return ["en", "es", "he", "ru"].contains { language in
            formatter.locale = Locale(identifier: language)
            guard let word = formatter.string(from: number as NSNumber)?.lowercased() else { return false }
            return tokens.contains { $0.hasPrefix(word.prefix(2)) }
        }
    }
    /// "Three eggs" of eggs saved in pieces: the food is its own unit. Only its last word counts, so two eggs are not two
    /// egg sandwiches. Endings may differ (egg/eggs, яйцо/яйца, ביצה/ביצים), but chips are not chicken.
    private static func countsItself(_ item: FoodItem, as unit: String) -> Bool {
        let counted = ["piece", "whole", "small", "medium", "large", "pieza", "unidad", "шт", "יחיד", "חתיכ"].contains { item.unit.lowercased().hasPrefix($0) }
        func last(_ text: String) -> Substring { text.lowercased().split { !$0.isLetter }.last ?? "" }
        let name = last(item.name), other = last(unit)
        return counted && name.commonPrefix(with: other).count >= max(3, max(name.count, other.count) - 2)
    }
    private static func unitKey(_ unit: String) -> String {
        let key = unit.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return key.count > 3 && key.hasSuffix("s") ? String(key.dropLast()) : key
    }
    private static func names(_ unit: String, in message: String) -> Bool {
        let key = unitKey(unit)
        return !key.isEmpty && message.lowercased().split { !$0.isLetter }.contains { unitKey(String($0)) == key }
    }

    /// The tool call that saves `correction`; removing a meal's only food asks first, as the food editor does.
    static func call(_ correction: FoodCorrection, item: FoodItem, meal: CoachContext.Meal) throws -> Transcript.ToolCall {
        var arguments: [String: Any] = ["meal_id": meal.id.uuidString, "item_id": item.id.uuidString, "expected_revision": meal.revision]
        if correction.removes {
            return meal.items.count > 1 ? try call("delete_item", arguments)
                : try call("ask_clarification", ["kind": "confirm", "candidates": [["meal_id": meal.id.uuidString]]])
        }
        arguments["quantity"] = correction.quantity
        guard correction.unit != nil || correction.kcal != nil else { return try call("correct_item", arguments) }
        arguments["unit"] = correction.unit
        arguments["nutrients"] = correction.kcal.map { [["nutrient": "kcal", "value": $0]] }
        return try call("edit_item", arguments)
    }

    static func readOnDevice(_ item: FoodItem, _ message: String) async throws -> LocalFix {
        // The saved amount stays out of the prompt: shown it, the model copies it.
        let session = LanguageModelSession(model: SystemLanguageModel.default, instructions: """
            Read one message in which a person corrects a food saved in their food diary, and fill in only what the message says.
            "five crackers": total 5 cracker. "4 spoons": total 4 spoon. "just the one bowl": total 1 bowl. "another cracker": more 1 cracker.
            "a quarter of it": share 0.25. "never had it": remove. "it was sourdough", "with cream too": differentFood.
            "seems a lot", "this is not right", "a small one": unclear.
            """)
        return try await session.respond(generating: LocalFix.self, options: GenerationOptions(sampling: .greedy)) {
            "Saved food: \(item.name), counted in \(item.unit)\nMessage: \(message)"
        }.content
    }
}
