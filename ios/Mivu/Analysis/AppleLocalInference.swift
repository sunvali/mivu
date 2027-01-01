import Foundation
import FoundationModels

/// On-device fallback. The full Coach request (~16K tokens) exceeds the on-device window (4K on iPhone 15 Pro),
/// so one guided generation tells a new meal from a correction, and AppleLocalCorrection reads what a correction changes.
@available(iOS 27.0, *)
extension AppleInference {
    @Generable struct LocalTurn {
        @Generable enum Intent { case log, edit, other }
        // Measured on-device: serving totals are reliable for countable servings, per-100 g values for weighed amounts.
        @Generable struct Food {
            @Guide(description: "The food as the message names it.") var name: String
            @Guide(description: "A plain generic name for a nutrition database search, such as diet cola for coke zero.") var searchName: String
            @Guide(description: "The amount the message states; 1 when it states none.") var quantity: Double
            @Guide(description: "g or ml when the message gives a weight or volume, otherwise the serving unit such as can, slice or piece.") var unit: String
            @Guide(description: "Total for the whole serving.") var kcal: Double
            @Guide(description: "Total grams for the whole serving.") var carbs: Double
            @Guide(description: "Total grams for the whole serving.") var protein: Double
            @Guide(description: "Total grams for the whole serving.") var fat: Double
            @Guide(description: "Per 100 g, or per 100 ml for drinks.") var kcalPer100g: Double
            var carbsPer100g: Double
            var proteinPer100g: Double
            var fatPer100g: Double
        }
        @Guide(description: "log: the message says or implies the person ate or drank something; a message that only names food, like coke zero or 200g chicken, is log. edit: it corrects the amount of something already logged, like make it 3. other: questions, thanks, greetings and anything else.")
        var intent: Intent
        @Guide(description: "For log: each food or drink named in the message with a realistic estimated serving and the total nutrition of that serving. Empty otherwise.")
        var foods: [Food]
        @Guide(description: "For edit: the food whose amount changes, as named in the message.")
        var editFood: String?
        @Guide(description: "For edit: the new total amount.")
        var editQuantity: Double?
    }

    struct LocalPrompt: Sendable {
        let text: String
        let images: [Data]
    }


    static func respondLocally(_ input: [CoachInferenceInput], namespace: Data?, table: NutritionTable = .bundled,
                               pick: (String, [NutritionTable.Food]) async throws -> Int = pickOnDevice,
                               generate: (LocalPrompt) async throws -> LocalTurn = generateOnDevice,
                               read: (FoodItem, String) async throws -> LocalFix = readOnDevice) async throws -> CoachInferenceResult {
        // Only Coach turns run on-device; onboarding targets use the formula estimate instead.
        guard namespace != nil else { throw ResponsesClient.Failure.invalidInput }
        var context: CoachContext?
        var texts: [String] = [], images: [Data] = [], outputs: [String] = []
        for item in input {
            if case let .functionOutput(_, output) = item { outputs.append(output) }
            guard case let .message(role, text, attached) = item else { continue }
            // The first marker is CoachEngine's; later ones can be food names inside the context itself.
            if role == .developer, let range = text.range(of: "Context: ") {
                context = try JSONDecoder().decode(CoachContext.self, from: Data(text[range.upperBound...].utf8))
                texts = []; images = [] // Earlier user messages are history, not this capture.
            } else if role == .user {
                texts.append(text); images += attached
            }
        }
        guard let context else { throw ResponsesClient.Failure.invalidInput }
        let today = WakingDayInstruction.today(context: context)
        let declined = { try result(text: String(localized: "I couldn't do that. With Apple Intelligence I can only change a food's amount or calories, or remove it."), calls: []) }
        if !outputs.isEmpty {
            // A rejected write saved nothing, so it is never "Done."
            if outputs.contains(where: { $0.contains(#""saved":false"#) }) { return try declined() }
            if let progress = outputs.lazy.compactMap({ try? JSONDecoder().decode(CoachProgress.self, from: Data($0.utf8)) }).first {
                let goal = progress.daily.goal, eaten = progress.daily.foodTotals?.kcal ?? 0
                // Before the first meal the line has no numbers, so the target itself is what is left.
                let line = CoachReplyLines.factLine(progress: [progress], goals: eaten > 0 ? [] : [goal].compactMap(\.self), workouts: [], preferencesRead: false, today: today)
                return try result(text: goal?.targets.kcal == nil ? line + " " + String(localized: "Set a calorie target to see how much is left.") : line, calls: [])
            }
            if let list = outputs.lazy.compactMap({ try? JSONDecoder().decode(RememberedFoodList.self, from: Data($0.utf8)) }).first { return try result(text: list.text, calls: []) }
            // Once the save step has run, CoachEngine words the reply from its own receipts.
            return try result(text: "Done.", calls: [])
        }
        let message = texts.joined(separator: "\n")
        switch images.isEmpty ? LocalMemoryRequest.read(message) : nil {
        case .list: return try result(text: "", calls: [try call("get_remembered_foods", [:])])
        case .remember(let food): return try result(text: "", calls: [try call("remember_food", ["name": food.name, "kcal": food.kcal, "per_quantity": food.amount, "unit": food.unit])])
        case .forget(let name) where context.profile.rememberedFoods?.contains { $0.names(name) } == true: return try result(text: "", calls: [try call("forget_food", ["name": name])])
        case .forget: return try result(text: String(localized: "I don’t remember calories for that food. Settings shows the foods I do."), calls: [])
        case .unclear: return try result(text: String(localized: "Tell me the food, its calories and what amount they are for, such as one slice or one cup."), calls: [])
        case nil: break
        }
        let replied = context.replyTo?.meal
        switch context.replyTo?.target {
        case .item(_, let itemID):
            // The food is already known, so this can only change it: a general reading logs it a second time.
            guard images.isEmpty, let meal = replied, meal.state == .saved, let item = meal.items.first(where: { $0.id == itemID }),
                  let correction = try await correction(of: item, among: meal.items, message: message, read: read) else { return try declined() }
            return try result(text: "", calls: [try call(correction, item: item, meal: meal)])
        case .meal(let id) where context.focus?.pendingQuestion?.kind == .confirm && context.focus?.pendingQuestion?.candidates == [.meal(mealID: id)] && ["Remove it", "Keep it"].contains(message):
            // CoachQuestionChips sends exactly these for its two buttons.
            if message == "Keep it" { return try result(text: String(localized: "OK"), calls: []) }
            guard let replied else { return try declined() }
            return try result(text: "", calls: [try call("delete_meal", ["meal_id": id.uuidString, "expected_revision": replied.revision])])
        case .weight, .workout: return try declined()
        case .meal where replied == nil: return try declined() // Deleted or too long to read: "it" must not become another meal.
        default: break
        }
        // The small model sees only the message: shown saved foods, it logs them again.
        let turn = try await generate(LocalPrompt(text: message, images: images))
        let words = NutritionTable.words
        let messageWords = words(message)
        // Without a photo, a food counts only when the message names it; the "slice" in "only one slice" names no pizza slice.
        let servings: Set = ["slice", "piece", "cup", "glass", "bowl", "can", "bottle", "serving", "portion"]
        let foods = turn.foods.filter { !images.isEmpty || !words($0.name).subtracting(servings).isDisjoint(with: messageWords) }

        // "It" is the meal the conversation last changed; date-only meal times tie, so eatenAt is only the fallback.
        let complete = context.meals.filter { $0.omittedItemCount == 0 }
        let latest = replied ?? context.focus?.lastChanged.flatMap { changed in complete.first { $0.id == changed.mealID } }
            ?? complete.max { $0.eatenAt < $1.eatenAt }
        let savedNames = (latest?.items ?? []).reduce(into: Set<String>()) { $0.formUnion(nameWords($1.name)) }
        let savedUnits = (latest?.items ?? []).reduce(into: Set<String>()) { $0.formUnion(words($1.unit)) }.subtracting(savedNames)
        let isAmount = images.isEmpty && (saysWhatWasLeft(message) || saysOnlySome(of: savedUnits, in: message, read: foods.map(\.name)))
        if turn.intent == .edit || isAmount, let latest {
            if case .day = context.replyTo?.target { return try declined() } // A day does not say which meal.
            // A named food must match a saved one; "make it three" names none and is safe only for a single-item meal.
            // Only words the message says count: on-device the model invents names ("chocolate" for "make it three").
            let named = nameWords(turn.editFood ?? "").intersection(messageWords)
            func matches(_ item: FoodItem) -> Int { nameWords(item.name).intersection(messageWords).count }
            let best = latest.items.map(matches).max() ?? 0, matched = best > 0 ? latest.items.filter { matches($0) == best } : []
            guard matched.count < 2 else { return try declined() } // "The chicken", with chicken soup and chicken salad.
            let elsewhere = matched.isEmpty && context.meals.contains { $0.items.contains { !nameWords($0.name).subtracting(servings).isDisjoint(with: messageWords) } }
            // In "I left a quarter" the model can name the quarter as the food; the correction checks what the share is of.
            let target = matched.first ?? ((isAmount || named.isEmpty) && !elsewhere && latest.items.count == 1 ? latest.items.first : nil)
            if let target {
                guard images.isEmpty, let correction = try await correction(of: target, among: latest.items, message: message, read: read) else { return try declined() }
                return try result(text: "", calls: [try call(correction, item: target, meal: latest)])
            }
            // Left over is a bare food mention such as "coke zero", or a change to a food that is not there or in an earlier meal.
            let mention = foods.reduce(into: Set<String>()) { $0.formUnion(words($1.name + " " + $1.unit)) }
            guard !isAmount, !foods.isEmpty, messageWords.isSubset(of: mention) || (turn.editFood == nil && turn.editQuantity == nil && !elsewhere) else { return try declined() }
        }
        // The model often reads "it was rye bread" as a new meal. It cannot replace a food, and must not add one.
        // "Only one banana" can be less of the saved one or a second one.
        if turn.intent != .other, images.isEmpty, replaces(savedNames, in: message) || saysOnlySome(of: savedNames.union(savedUnits), in: message, read: foods.map(\.name)) { return try declined() }
        if turn.intent != .other, !foods.isEmpty {
            // Same "today" CoachEngine tells the cloud model: the open day on a travel day.
            let date = today
            var items: [[String: Any]] = []
            for food in foods {
                let weighed = ["g", "gram", "grams", "ml", "milliliter", "milliliters"].contains(food.unit.lowercased())
                func rounded(_ value: Double?) -> Double { (min(max(value ?? 0, 0), 100_000) * 10).rounded() / 10 }
                // Numbers come from the USDA table when the on-device model confirms a match and a portion weight exists.
                if let (match, grams) = try await tableMatch(food, weighed: weighed, table: table, pick: pick) {
                    let nutrition = match.per100Grams.scaled(by: grams / 100)
                    items.append(["name": food.name, "quantity": food.quantity, "unit": food.unit, "kcal": rounded(nutrition.kcal),
                                  "carbs": rounded(nutrition.carbs), "protein": rounded(nutrition.protein), "fat": rounded(nutrition.fat)])
                    continue
                }
                func value(_ total: Double, _ per100: Double) -> Double {
                    (min(max(weighed ? per100 * food.quantity / 100 : total, 0), 100_000) * 10).rounded() / 10
                }
                let carbs = value(food.carbs, food.carbsPer100g), protein = value(food.protein, food.proteinPer100g)
                let fat = value(food.fat, food.fatPer100g), fromMacros = (4 * (carbs + protein) + 9 * fat).rounded()
                // Calories cannot sit far below what the macros imply; alcohol only raises them, so no upper bound.
                var kcal = value(food.kcal, food.kcalPer100g)
                if kcal < 0.7 * fromMacros { kcal = fromMacros }
                items.append(["name": food.name, "quantity": food.quantity, "unit": food.unit, "kcal": kcal, "carbs": carbs, "protein": protein, "fat": fat])
            }
            return try result(text: "", calls: [try call("log_food", ["target_local_date": date, "items": items])])
        }
        if turn.intent == .other, images.isEmpty {
            // The small model cannot answer from the diary, so a question gets how today stands, read by the app.
            if case .day = context.replyTo?.target { return try declined() }
            return try result(text: "", calls: [try call("get_progress", ["ending_on": today, "days": 1])])
        }
        return try declined()
    }

    /// The matched table entry and total grams, or nil to keep the model's estimate.
    private static func tableMatch(_ food: LocalTurn.Food, weighed: Bool, table: NutritionTable,
                                   pick: (String, [NutritionTable.Food]) async throws -> Int) async throws -> (NutritionTable.Food, Double)? {
        // A general search name can miss the food: toast searched as "bread" has no match until its own name is tried.
        var found: NutritionTable.Food?
        for phrase in food.searchName == food.name ? [food.name] : [food.searchName, food.name] where found == nil {
            guard let options = try? table.search(phrase), !options.isEmpty else { continue }
            do {
                let choice = try await pick("\(food.quantity.formatted()) \(food.unit) \(food.name)", options)
                found = options.indices.contains(choice - 1) ? options[choice - 1] : nil
            } catch is CancellationError { throw CancellationError() }
            catch { return nil } // A failed pick keeps the estimate rather than failing the turn.
        }
        guard let match = found else { return nil }
        // shortcut: ml counts as grams, close for drinks; use FNDDS "fl oz" portions if density matters.
        // Only a weighed amount or a portion naming the person's own unit is trusted; synonyms and default servings
        // measured worse than the model's estimate (e.g. a 60 g default "cookie" serving).
        let one = try? table.portionGrams(code: match.code, unit: food.unit) ?? (NutritionTable.words(food.unit) == ["piece"] ? table.wholeGrams(match, named: food.searchName + " " + food.name) : nil)
        let portion = one.map { $0 * food.quantity }
        guard let grams = weighed ? food.quantity : portion, grams > 0 else { return nil }
        return (match, grams)
    }

    @Generable struct Pick {
        @Guide(description: "The number of the option that is the same food, or 0 when none is.", .range(0...5)) var option: Int
    }

    static func pickOnDevice(_ phrase: String, _ options: [NutritionTable.Food]) async throws -> Int {
        let session = LanguageModelSession(model: SystemLanguageModel.default, instructions: """
            Match a food to a nutrition database entry. Choose the plainest entry that is the same food and preparation.
            """)
        let list = options.enumerated().map { "\($0.offset + 1). \($0.element.description)" }.joined(separator: "\n")
        return try await session.respond(generating: Pick.self, options: GenerationOptions(sampling: .greedy)) {
            "Food: \(phrase)\nOptions:\n\(list)"
        }.content.option
    }

    static func generateOnDevice(_ prompt: LocalPrompt) async throws -> LocalTurn {
        // Apple's guidance for the ~3B model: one task, a few examples, greedy sampling for extraction.
        let session = LanguageModelSession(model: SystemLanguageModel.default, instructions: """
            Read one food diary message and fill in the result. A question is other, even when it mentions food. \
            When an amount is missing, estimate a typical serving. \
            Zero, diet and sugar-free drinks, water, black coffee and plain tea have almost no calories or carbs.
            """)
        let images = try prompt.images.map { try attachment($0).cgImage }
        return try await session.respond(generating: LocalTurn.self, options: GenerationOptions(sampling: .greedy)) {
            prompt.text
            for image in images { Attachment(image) }
        }.content
    }



    static func call(_ name: String, _ arguments: [String: Any]) throws -> Transcript.ToolCall {
        let json = String(decoding: try JSONSerialization.data(withJSONObject: arguments), as: UTF8.self)
        return Transcript.ToolCall(id: UUID().uuidString, toolName: name, arguments: try GeneratedContent(json: json))
    }
}
