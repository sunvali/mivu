import Foundation
import CoreFoundation

enum CoachWriteMode: Equatable, Sendable { case uninterrupted, replayOnly }

enum CoachWrite: Sendable {
    case manual(CoachManualEdit, patchKey: String? = nil)
    case food(date: String, items: [FoodItem], eatenAt: Date?, reviewFirst: Bool = false, title: String? = nil)
    case correction(mealID: UUID, item: FoodItem, revision: Int)
    case close(date: String, completeness: DayCompleteness)
    case weight(date: String, value: Double, unit: String, revision: Int?)
    case correctWeight(id: UUID, value: Double, unit: String, revision: Int)
    case workout(date: String, draft: WorkoutDraft)
    case editWorkout(id: UUID, draft: WorkoutDraft, revision: Int)
    case deleteWeight(id: UUID, revision: Int)
    case deleteWorkout(id: UUID, revision: Int)
    var target: String {
        switch self {
        case .manual(let edit, let patchKey): edit.target + (patchKey.map { "/" + $0 } ?? "")
        case .food(let date, _, _, _, _): "food/\(date)"
        case .correction(let meal, let item, _): "correct/\(meal.uuidString)/\(item.id.uuidString)"
        case .close(let date, _): "close/\(date)"
        case .weight(let date, _, _, _): "weight/\(date)"
        case .correctWeight(let id, _, _, _): "correct_weight/\(id.uuidString)"
        case .workout(let date, _): "workout/\(date)"
        case .editWorkout(let id, _, _): "edit_workout/\(id.uuidString)"
        case .deleteWeight(let id, _): "delete_weight/\(id.uuidString)"
        case .deleteWorkout(let id, _): "delete_workout/\(id.uuidString)"
        }
    }
}

enum CoachClarification: String, CaseIterable, Codable, Sendable {
    case portion, food, day, meal, workout, confirm
    var question: String {
        switch self {
        case .portion: String(localized: "How much did you eat? Give grams, a serving size, or a container size.")
        case .food: String(localized: "What food did you eat?")
        case .day: String(localized: "Which day should this be recorded on?")
        case .meal: String(localized: "Which meal do you mean?")
        case .workout: String(localized: "Which workout do you mean?")
        case .confirm: String(localized: "Remove this whole meal?")
        }
    }
}

enum CoachCommand: Sendable {
    case clarification(CoachClarification, candidates: [CoachReply.Target], about: String?, options: [String])
    case goals(String)
    case preferences
    case context
    case meal(UUID)
    case meals(date: String, afterMealID: UUID?)
    case findMeals(query: String, from: String?, to: String?)
    case lookup(String)
    case progress(endingOn: String, days: Int)
    case workout(UUID)
    case write(CoachWrite)
    case setModel(String)
    /// Options to show as cards; nothing is saved.
    case suggest([CoachPick])
    /// Missed or half-logged days to show as a list; nothing is skipped.
    case reviewDays(from: String?, to: String?)
    case rememberedFoods

    /// New foods remember the model that estimated them, and take the calories the person taught Pip; edits keep the food's original source.
    func estimated(by model: String, remembered: [RememberedFood] = [], message: String? = nil) -> CoachCommand {
        func tag(_ items: [FoodItem]) -> [FoodItem] {
            RememberedFood.apply(remembered, to: items.map { var item = $0; item.estimatedBy = model; return item }, message: message)
        }
        switch self {
        case let .write(.food(date, items, eatenAt, reviewFirst, title)):
            return .write(.food(date: date, items: tag(items), eatenAt: eatenAt, reviewFirst: reviewFirst, title: title))
        case let .write(.manual(.append(mealID, items, revision, title), patchKey)):
            return .write(.manual(.append(mealID: mealID, items: tag(items), revision: revision, title: title), patchKey: patchKey))
        default: return self
        }
    }
}

/// Only declared operations cross the model-to-diary boundary.
enum CoachTools {
    static let namespace = "mivu"
    static func object(_ properties: [String: Any], required: [String]) -> [String: Any] {
            var normalized = properties
            for (key, value) in properties where !required.contains(key) {
                guard var field = value as? [String: Any] else { continue }
                let types = (field["type"] as? [String]) ?? (field["type"] as? String).map { [$0] } ?? []
                field["type"] = types.contains("null") ? types : types + ["null"]
                normalized[key] = field
            }
            return ["type": "object", "properties": normalized, "required": properties.keys.sorted(), "additionalProperties": false]
    }
    static var mealTitleSchema: [String: Any] { ["type": "string", "description": "When the meal has 2 or more foods after this call, a short name for the whole meal in the app language, 2 to 4 words, as a person would call it (Chicken and rice, Shakshuka with bread); no amounts, calories or emoji. Null for one food."] }
    /// With no argument, the base contract shared with other ports (`fixtures/coach/tools.json`).
    /// The iOS engine passes the subjects the person's diet chips make Pip check: that adds the chip
    /// switch to update_preferences, and `checks` on foods when there is a subject.
    /// `portions` adds `groups` on foods, for a person whose goal counts in portions.
    /// `picks` adds suggest_options, review_days, skip_days and the remembered food tools, which only the iOS engine sends.
    static func declarations(checking watched: [String]? = nil, portions: Bool = false, picks: Bool = false) throws -> Data {
        let subjects = watched ?? []
        let groups: [String: Any]? = portions ? ["type": "array", "description": "The portion groups this food counts in, following the portion rules. Empty for a free food.",
            "items": ["type": "string", "enum": FoodGroup.allCases.map(\.rawValue)]] : nil
        let string: [String: Any] = ["type": "string"]
        let number: [String: Any] = ["type": ["number", "null"]]
        let checks: [String: Any]? = subjects.isEmpty ? nil : ["type": "array", "description": "One entry per watched subject for this food, following the food check rules.",
            "items": object(["about": ["type": "string", "enum": subjects], "level": ["type": "string", "enum": FoodCheck.Level.allCases.map(\.rawValue)],
                             "reason": ["type": "string", "description": "One short sentence, at most \(FoodCheck.maximumReason) characters."]], required: ["about", "level", "reason"])]
        let food = object((checks.map { ["checks": $0] } ?? [:]).merging(groups.map { ["groups": $0] } ?? [:]) { _, new in new }.merging(["name": string, "quantity": ["type":"number"], "unit": string,
            "kcal": number, "carbs": number, "protein": number, "fat": number,
            "evidence_id": ["type":["integer", "null"]],
            "from_label": ["type": "boolean", "description": "True only when kcal and macros were read from a nutrition label visible in this turn's photos and scaled to the eaten amount."]]) { _, new in new }, required: ["name", "quantity", "unit", "kcal", "carbs", "protein", "fat"])
        let integer: [String: Any] = ["type": "integer"]
        let mealTitle = mealTitleSchema
        let unconfirmedTime: [String: Any] = ["type": "string", "description": "Use null when no time was supplied. A valid local date or ISO 8601 string is accepted for compatibility but ignored; it cannot change the requested tracking day or establish an exact time."]
        let exercise = object(["name": string, "sets": ["type": "array", "items": object(["repetitions": integer, "load_kg": number], required: ["repetitions", "load_kg"])]], required: ["name", "sets"])
        let workout: [String: Any] = ["kind": ["type": "string", "enum": ["strength", "cardio", "other"]], "duration_minutes": integer, "exercises": ["type": "array", "items": exercise], "estimated_burn_kcal": number, "burn_source": ["type": ["string", "null"], "enum": ["userEstimate", "modelEstimate", NSNull()]], "performed_at": unconfirmedTime]
        let schemas: [(String, String, [String: Any])] = [
            ("ask_clarification", "Ask before logging only when food, serving, day or an existing record is genuinely ambiguous. Unknown exact grams or milliliters alone do not block a clearly labelled estimate from text, photos or a clear matching committed portion. Choose portion for an ambiguous serving, food only when no reasonable food guess exists, day for the recording date, meal or workout for an ambiguous existing record. Use this tool alone in its call. When a message names several foods, log the clear ones before asking. For the one unclear food, set about to the person's name for it without the amount, and options to 2 or 3 short plain names of the most likely foods it could be; the app shows them as one-tap answers. Add candidates (at most 4 real meal_id, optional item_id) when the choice is among known records. Use kind confirm with exactly one meal candidate (meal_id only) before deleting a whole meal. The app displays its own question; the user answers in a new turn.", object(["kind": ["type": "string", "enum": CoachClarification.allCases.map(\.rawValue)], "candidates": ["type": "array", "maxItems": 4, "items": object(["meal_id": string, "item_id": string], required: ["meal_id"])], "about": string, "options": ["type": "array", "maxItems": 3, "items": string]], required: ["kind"])),
            ("set_model", "Switch which ChatGPT model answers from the next message on, only when the person asks to change models. Pass the model's name as they said it. If the result says changed false, reply in one short line naming the available models it lists, if any, and say they can also pick one from the menu under the Coach title; never call ask_clarification for this. Never claim a switch unless the result says changed true.", object(["model": string], required: ["model"])),
            ("get_progress", "Read actual progress for an inclusive 1, 7 or 30 calendar-day window. Real record IDs/revisions and omitted counts support historical corrections. Food remaining and estimated burn are separate; adherence means Within 10% of target.", object(["ending_on": string, "days": ["type": "integer", "enum": [1, 7, 30]]], required: ["ending_on", "days"])),
            ("get_workout", "Read a complete owned workout before replacement/edit. Oversized records are refused; never replace unseen sets.", object(["workout_id": string], required: ["workout_id"])),
            ("log_weight", "Log one weight per date. Corrections require expected_revision; historical correction after travel must use retrieved weight_id, preserving day and measured time. Model measured_at cannot confirm exact time. Current morning weight explicitly starts that waking day.", object(["local_date": string, "value": ["type": "number"], "unit": ["type": "string", "enum": ["kg", "lb"]], "weight_id": string, "expected_revision": integer, "measured_at": unconfirmedTime], required: ["local_date", "value", "unit"])),
            ("log_workout", "Log one new session per turn/date; another session needs another turn. Timestamps are unconfirmed date-only. Estimated burn stays separate from food.", object(workout.merging(["local_date": string]) { _, new in new }, required: ["local_date", "kind", "duration_minutes", "exercises"])),
            ("edit_workout", "Replace a complete retrieved workout using its real ID/revision. Preserve its day/time; include all existing sets that should remain.", object(workout.merging(["workout_id": string, "expected_revision": integer]) { _, new in new }, required: ["workout_id", "expected_revision", "kind", "duration_minutes", "exercises"])),
            ("delete_workout", "Delete an owned workout with its actual revision.", object(["workout_id": string, "expected_revision": integer], required: ["workout_id", "expected_revision"])),
            ("delete_weight", "Delete an owned weight with its actual revision.", object(["weight_id": string, "expected_revision": integer], required: ["weight_id", "expected_revision"])),
            ("get_context", "Read actual bounded diary and capture clock. truncated and omittedMeals explicitly mark details not included.", object([:], required: [])),
            ("get_meals_for_date", "Read at most 20 actual dated meal candidates across matching diary days. Use captured calendar date and original description to identify lunch; date-only noon is not evidence. hasMore and omissions cannot establish uniqueness. Retrieve get_meal before correction.", object(["target_local_date": string, "after_meal_id": string], required: ["target_local_date"])),
            ("find_meals", "Search saved meals by food name, newest first, at most 10 candidates with their dates. Optional inclusive from_date/to_date local dates. Use for older references; call get_meal on the chosen meal before any edit or delete of it.", object(["query": string, "from_date": string, "to_date": string], required: ["query"])),
            ("get_meal", "Retrieve actual owner-scoped meal by UUID before correction. omittedItemCount marks unavailable details requiring manual review.", object(["meal_id": string], required: ["meal_id"])),
            ("lookup_nutrition", "Search retrieved nutrition evidence; unavailable means use clearly uncertain estimates.", object(["query":string], required: ["query"])),
            ("log_food", "Log all new foods for this turn/date once, keeping new intake distinct from earlier reviews. For a clear repeat, reuse the most recent matching committed quantity/unit as an uncertain estimate, never an unaccepted proposal. Explicit current amounts or labels and visible changed food or serving override history; a same-food photo without a measurable amount keeps a clear matching committed portion. Interpret photos with their description. For photo-only intake, estimate the visible serving first, then a labelled typical serving when identified but unmeasurable, without claiming unseen mixture ratios are verified. On a saved manual meal append only newly named foods, preserving every existing item; correct existing foods with correct_item. Nutrition numbers are portion totals; for a photographed nutrition label set from_label true. Only retrieved evidence_id with grams replaces estimates. Without eaten_at, food for today's date is stamped with the send time and other dates stay date-only. Set review_first true when the user wants a proposal before totals.", object(["target_local_date":string, "items":["type":"array", "items":food], "eaten_at":["type": "string", "description": "Local wall clock yyyy-MM-dd HH:mm (24-hour, real calendar date) of eating, only when the user stated a time (\"at 8\", \"yesterday at noon\") or a relative one (\"an hour ago\"), worked out from the captured local clock; otherwise null. Never guess a time from a meal name."], "review_first":["type":"boolean"], "meal_title": mealTitle], required: ["target_local_date", "items"])),
            ("copy_meal", "Log again, unchanged, a saved meal the user quoted to repeat when their message keeps the same foods and amounts. Call get_meal on it first. Copies its items and nutrition exactly as a new meal on target_local_date. If they changed foods or amounts, or get_meal fails, use log_food instead.", object(["source_meal_id": string, "expected_revision": ["type": "integer"], "target_local_date": string, "eaten_at": ["type": "string", "description": "Same rules as log_food eaten_at; otherwise null."]], required: ["source_meal_id", "expected_revision", "target_local_date"])),
            ("correct_item", "Correct only quantity on a retrieved actual item, preserving its nutrition basis and sources.", object(["meal_id":string,"item_id":string,"expected_revision":["type":"integer"],"quantity":["type":"number"]], required: ["meal_id","item_id","expected_revision","quantity"])),
        ] + manualSchemas(food: food, checks: checks, groups: groups, dietChips: watched != nil) + (picks ? [
            ("suggest_options", CoachPicks.toolDescription, object(["options": ["type": "array", "maxItems": 4, "items": object(
                (checks.map { ["checks": $0] } ?? [:]).merging(groups.map { ["groups": $0] } ?? [:]) { _, new in new }
                    .merging(["name": string, "reason": string, "kcal": number, "carbs": number, "protein": number, "fat": number]) { _, new in new },
                required: ["name", "reason", "kcal", "carbs", "protein", "fat"])]], required: ["options"])),
            ("review_days", DayReview.reviewDescription, object(["from_date": string, "to_date": string], required: [])),
            ("skip_days", DayReview.skipDescription, object(["only_unfinished": ["type": "boolean"], "from_date": string, "to_date": string, "keep_dates": ["type": "array", "items": string]], required: ["only_unfinished"])),
            ("get_remembered_foods", "Read every food whose calories the person asked Pip to remember. Call it when they ask what Pip remembers about their foods.", object([:], required: [])),
            ("remember_food", "From now on use the person's own calories for a food, replacing any value it had. Only when they ask to remember, always use or change a value, or agree to it; never on your own, and do not offer it: the app offers after a correction. Foods already logged do not change. kcal is for per_quantity of unit: 45 kcal per 100 ml is kcal 45, per_quantity 100, unit ml; ask for the amount when they gave none. name is the food alone, in their words. Write unit in English, such as g, ml, slice, piece or cup.",
             object(["name": string, "kcal": ["type": "number"], "per_quantity": ["type": "number"], "unit": string], required: ["name", "kcal", "per_quantity", "unit"])),
            ("forget_food", "Stop using the remembered calories for a food, when the person asks. name is the food as it is remembered; call get_remembered_foods first when their words may differ. Foods already logged do not change.", object(["name": string], required: ["name"]))
        ] : [])
        let tools = schemas.map { ["type":"function", "name":$0.0, "description":$0.1, "parameters":$0.2, "strict":true] as [String: Any] }
        return try JSONSerialization.data(withJSONObject: ["type":"namespace", "name":namespace, "description":"Private local diary and progress operations", "tools":tools])
    }
    static func parse(_ call: CoachToolCall, meals: [CoachContext.Meal], evidence: [Int: FoodEvidenceRecord], receipts: [CoachReceipt], workouts: [WorkoutSession] = [], found: [CoachMealCandidate] = [], zone: String? = nil, watched: [String] = []) throws -> CoachCommand {
        guard call.namespace == namespace, call.arguments.utf8.count <= 65_536,
              let data = call.arguments.data(using: .utf8),
              let args = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw CoachError.invalidTool }
        func keys(_ allowed: Set<String>, _ required: Set<String>) throws {
            guard Set(args.keys).isSubset(of: allowed), required.isSubset(of: Set(args.keys)) else { throw CoachError.invalidArguments }
        }
        func string(_ name: String) throws -> String {
            guard let value = args[name] as? String, !value.isEmpty, value.utf8.count <= 500 else { throw CoachError.invalidArguments }; return value
        }
        func uuid(_ name: String) throws -> UUID { guard let id = UUID(uuidString: try string(name)) else { throw CoachError.invalidArguments }; return id }
        func date(_ name: String) throws -> String {
            let value = try string(name); guard validLocalDate(value) else { throw CoachError.invalidArguments }; return value
        }
        func integer(_ name: String, _ range: ClosedRange<Int>) throws -> Int {
            guard let value = number(args[name]), value.rounded() == value, value >= Double(range.lowerBound), value <= Double(range.upperBound) else { throw CoachError.invalidArguments }; return Int(value)
        }
        func revision() throws -> Int { try integer("expected_revision", 1...999_999) }
        // Only a local wall clock on the target calendar or waking day sets the time; a mismatch is dropped
        // rather than failing the log, and legacy date or ISO syntax stays valid but ignored.
        func eatenAt(on day: String) throws -> Date? {
            if let zone, let clock = args["eaten_at"] as? String, let at = diaryLocalInstant(clock, zone: zone) {
                return [diaryDateLabel(at, zone: zone), wakingDateLabel(at, zone: zone)].contains(day) ? at : nil
            }
            try unconfirmedTime("eaten_at"); return nil
        }
        func unconfirmedTime(_ name: String) throws {
            guard let raw = args[name], !(raw is NSNull) else { return }
            guard let value = raw as? String else { throw CoachError.invalidArguments }
            let formatter = ISO8601DateFormatter()
            if validLocalDate(value) || formatter.date(from: value) != nil { return }
            formatter.formatOptions.insert(.withFractionalSeconds)
            guard formatter.date(from: value) != nil else { throw CoachError.invalidArguments }
        }
        func draft() throws -> WorkoutDraft {
            guard let kind = WorkoutKind(rawValue: try string("kind")), let rows = args["exercises"] as? [[String: Any]], rows.count <= 100 else { throw CoachError.invalidArguments }
            let exercises = try rows.map { row -> WorkoutExercise in
                guard Set(row.keys) == ["name", "sets"], let name = row["name"] as? String, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, name.count <= 200,
                      let sets = row["sets"] as? [[String: Any]], sets.count <= 100 else { throw CoachError.invalidArguments }
                return WorkoutExercise(name: name, sets: try sets.map { set in
                    guard Set(set.keys).isSubset(of: ["repetitions", "load_kg"]), let reps = number(set["repetitions"]), reps.rounded() == reps, (1...10_000).contains(reps) else { throw CoachError.invalidArguments }
                    var load: Double?
                    if let raw = set["load_kg"], !(raw is NSNull) { guard let value = number(raw), (0...100_000).contains(value) else { throw CoachError.invalidArguments }; load = value }
                    return WorkoutSet(repetitions: Int(reps), loadKg: load)
                })
            }
            var burn: Double?, source: WorkoutBurnSource?
            if let raw = args["estimated_burn_kcal"], !(raw is NSNull) { guard let value = number(raw), (0...100_000).contains(value) else { throw CoachError.invalidArguments }; burn = value }
            if let raw = args["burn_source"], !(raw is NSNull) { guard let value = raw as? String, let parsed = WorkoutBurnSource(rawValue: value), parsed != .health, burn != nil else { throw CoachError.invalidArguments }; source = parsed }
            try unconfirmedTime("performed_at")
            return WorkoutDraft(kind: kind, durationMinutes: try integer("duration_minutes", 1...1440), exercises: exercises, estimatedBurnKcal: burn, burnSource: source)
        }
        switch call.name {
        case "ask_clarification":
            try keys(["kind", "candidates", "about", "options"], ["kind"])
            guard let kind = CoachClarification(rawValue: try string("kind")) else { throw CoachError.invalidArguments }
            var candidates: [CoachReply.Target] = []
            if let raw = args["candidates"], !(raw is NSNull) {
                guard let rows = raw as? [[String: Any]], rows.count <= 4 else { throw CoachError.invalidArguments }
                candidates = try rows.map { row in
                    // Meals found by search this turn are real records too; edits still require get_meal.
                    guard Set(row.keys).isSubset(of: ["meal_id", "item_id"]), let id = (row["meal_id"] as? String).flatMap(UUID.init(uuidString:)),
                          let items = meals.first(where: { $0.id == id })?.items.map(\.id) ?? found.first(where: { $0.id == id })?.items.map(\.id) else { throw CoachError.invalidArguments }
                    guard let raw = row["item_id"], !(raw is NSNull) else { return .meal(mealID: id) }
                    guard let item = (raw as? String).flatMap(UUID.init(uuidString:)), items.contains(item) else { throw CoachError.invalidArguments }
                    return kind == .confirm ? .meal(mealID: id) : .item(mealID: id, itemID: item)
                }
            }
            // Removing a whole meal needs one explicit meal to name; a named food stands for its meal.
            guard kind != .confirm || candidates.count == 1 else { throw CoachError.invalidArguments }
            func words(_ raw: Any) throws -> String {
                guard let words = (raw as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !words.isEmpty, words.count <= 60, !words.contains(where: \.isNewline) else { throw CoachError.invalidArguments }
                return words
            }
            let about = try args["about"].flatMap { $0 is NSNull ? nil : try words($0) }
            var options: [String] = []
            if let raw = args["options"], !(raw is NSNull) {
                guard kind == .food, candidates.isEmpty, let rows = raw as? [Any], rows.count <= 3 else { throw CoachError.invalidArguments }
                options = try rows.map(words)
                guard Set(options).count == options.count else { throw CoachError.invalidArguments }
            }
            return .clarification(kind, candidates: candidates, about: about, options: options)
        case "get_progress":
            try keys(["ending_on", "days"], ["ending_on", "days"])
            let days = try integer("days", 1...30); guard [1, 7, 30].contains(days) else { throw CoachError.invalidArguments }
            return .progress(endingOn: try date("ending_on"), days: days)
        case "get_workout": try keys(["workout_id"], ["workout_id"]); return .workout(try uuid("workout_id"))
        case "log_weight":
            try keys(["local_date", "value", "unit", "weight_id", "expected_revision", "measured_at"], ["local_date", "value", "unit"])
            let label = try date("local_date"), unit = try string("unit")
            guard let value = number(args["value"]), value > 0, value <= 1500, ["kg", "lb"].contains(unit) else { throw CoachError.invalidArguments }
            try unconfirmedTime("measured_at")
            if let id = args["weight_id"], !(id is NSNull) { return .write(.correctWeight(id: try uuid("weight_id"), value: value, unit: unit, revision: try revision())) }
            let expectedRevision = args["expected_revision"]
            return .write(.weight(date: label, value: value, unit: unit, revision: expectedRevision == nil || expectedRevision is NSNull ? nil : try revision()))
        case "log_workout", "edit_workout":
            let fields: Set<String> = ["kind", "duration_minutes", "exercises", "estimated_burn_kcal", "burn_source", "performed_at"]
            if call.name == "log_workout" {
                try keys(fields.union(["local_date"]), ["local_date", "kind", "duration_minutes", "exercises"])
                return .write(.workout(date: try date("local_date"), draft: try draft()))
            }
            try keys(fields.union(["workout_id", "expected_revision"]), ["workout_id", "expected_revision", "kind", "duration_minutes", "exercises"])
            let id = try uuid("workout_id"), expectedRevision = try revision()
            guard workouts.contains(where: { $0.id == id && $0.revision == expectedRevision }) || receipts.contains(where: { $0.workoutID == id && $0.operationKey.hasSuffix("/edit_workout/" + id.uuidString) }) else { throw CoachError.invalidArguments }
            return .write(.editWorkout(id: id, draft: try draft(), revision: expectedRevision))
        case "delete_weight":
            try keys(["weight_id", "expected_revision"], ["weight_id", "expected_revision"])
            return .write(.deleteWeight(id: try uuid("weight_id"), revision: try revision()))
        case "delete_workout":
            try keys(["workout_id", "expected_revision"], ["workout_id", "expected_revision"])
            return .write(.deleteWorkout(id: try uuid("workout_id"), revision: try revision()))
        case "get_context": try keys([], []); return .context
        case "get_meal": try keys(["meal_id"], ["meal_id"]); return .meal(try uuid("meal_id"))
        case "set_model":
            try keys(["model"], ["model"]); let name = try string("model")
            guard !name.isEmpty, name.utf8.count <= 100 else { throw CoachError.invalidArguments }; return .setModel(name)
        case "suggest_options": try keys(["options"], ["options"]); return .suggest(try CoachPicks.parse(args["options"], watched: watched))
        case "review_days":
            try keys(["from_date", "to_date"], []); let period = try dayPeriod(args); return .reviewDays(from: period.from, to: period.to)
        case "get_remembered_foods": try keys([], []); return .rememberedFoods
        case "lookup_nutrition":
            try keys(["query"], ["query"]); let query = try string("query")
            guard query.utf8.count <= 200 else { throw CoachError.invalidArguments }; return .lookup(query)
        case "log_food":
            try keys(["target_local_date", "items", "eaten_at", "review_first", "meal_title"], ["target_local_date", "items"])
            let items = try foodItems(args["items"], evidence: evidence)
            let day = try string("target_local_date"), eatenAt = try eatenAt(on: day)
            var reviewFirst = false
            if let raw = args["review_first"], !(raw is NSNull) {
                guard let value = raw as? NSNumber, CFGetTypeID(value) == CFBooleanGetTypeID() else { throw CoachError.invalidArguments }
                reviewFirst = value.boolValue
            }
            return .write(.food(date: day, items: items, eatenAt: eatenAt, reviewFirst: reviewFirst, title: mealTitle(args)))
        case "copy_meal":
            // A quoted meal logged again unchanged: same foods and nutrition, fresh item IDs, as a new meal.
            try keys(["source_meal_id", "expected_revision", "target_local_date", "eaten_at"], ["source_meal_id", "expected_revision", "target_local_date"])
            let id = try uuid("source_meal_id"), expected = try revision()
            guard let source = meals.first(where: { $0.id == id && $0.revision == expected }), !source.items.isEmpty else { throw CoachError.invalidArguments }
            let items = source.items.map { var item = $0; item.id = UUID(); return item }
            try validateItems(items)
            let day = try date("target_local_date")
            return .write(.food(date: day, items: items, eatenAt: try eatenAt(on: day), reviewFirst: false))
        case "get_meals_for_date":
            try keys(["target_local_date", "after_meal_id"], ["target_local_date"])
            let cursor = args["after_meal_id"] == nil || args["after_meal_id"] is NSNull ? nil : try uuid("after_meal_id")
            return .meals(date: try date("target_local_date"), afterMealID: cursor)
        case "find_meals":
            try keys(["query", "from_date", "to_date"], ["query"])
            let query = try string("query"); guard !query.isEmpty, query.count <= 100 else { throw CoachError.invalidArguments }
            func optionalDate(_ key: String) throws -> String? { args[key] == nil || args[key] is NSNull ? nil : try date(key) }
            return .findMeals(query: query, from: try optionalDate("from_date"), to: try optionalDate("to_date"))
        case "correct_item":
            try keys(["meal_id", "item_id", "expected_revision", "quantity"], ["meal_id", "item_id", "expected_revision", "quantity"])
            let mealID = try uuid("meal_id"), itemID = try uuid("item_id")
            guard let revision = number(args["expected_revision"]), revision >= 0, revision < 1_000_000, revision.rounded() == revision,
                  let meal = meals.first(where: { $0.id == mealID }),
                  (meal.revision == Int(revision) || receipts.contains(where: { $0.mealID == mealID && $0.itemID == itemID })) ,
                  var item = meal.items.first(where: { $0.id == itemID }), let quantity = number(args["quantity"]) else { throw CoachError.invalidArguments }
            item.quantity = quantity; try validateItems([item])
            return .write(.correction(mealID: mealID, item: item, revision: Int(revision)))
        default: return try parseManual(call, args: args, meals: meals, evidence: evidence, receipts: receipts)
        }
    }

    /// An optional model-named meal title; a missing, blank or oversized one is dropped so it never blocks logging.
    static func mealTitle(_ args: [String: Any]) -> String? {
        guard let text = (args["meal_title"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), (1...80).contains(text.count) else { return nil }
        return text
    }
    static func foodItems(_ raw: Any?, evidence: [Int: FoodEvidenceRecord]) throws -> [FoodItem] {
            guard let rows = raw as? [[String: Any]], !rows.isEmpty, rows.count <= 200 else { throw CoachError.invalidArguments }
            return try rows.map { row -> FoodItem in
                guard Set(row.keys).isSubset(of: ["name","quantity","unit","kcal","carbs","protein","fat","evidence_id","from_label","checks","groups"]),
                      let name = row["name"] as? String, let quantity = number(row["quantity"]),
                      let unit = row["unit"] as? String else { throw CoachError.invalidArguments }
                func nutrient(_ key: String) throws -> Double? {
                    guard let value = row[key], !(value is NSNull) else { return nil }
                    guard let result = number(value) else { throw CoachError.invalidArguments }; return result
                }
                var item = FoodItem(name: name, quantity: quantity, unit: unit,
                    nutrition: try NutritionValues(kcal: nutrient("kcal"), carbs: nutrient("carbs"), protein: nutrient("protein"), fat: nutrient("fat")),
                    provenance: .estimate, reference: "Unverified portion estimate", uncertain: true)
                // The model's reading and the eaten portion stay unverified, so uncertain remains true.
                if row["from_label"] as? Bool == true { item.provenance = .confirmedLabel; item.reference = "Read from package label" }
                if let idValue = row["evidence_id"], !(idValue is NSNull) {
                    guard let value = number(idValue), value > 0, value.rounded() == value, value < Double(Int.max),
                          let record = evidence[Int(value)], ["g", "gram", "grams"].contains(unit.lowercased()) else { throw CoachError.invalidArguments }
                    item.name = record.name
                    item.nutritionBasis = record.per100Grams.scaled(by: 0.01)
                    item.nutrition = record.per100Grams.scaled(by: quantity / 100)
                    item.provenance = .identifiedSource; item.reference = record.reference
                    // A known food source does not verify its identification or portion.
                    item.uncertain = true
                }
                item.checks = checks(row["checks"]); item.groups = groups(row["groups"])
                try validateItems([item]); return item
            }
    }
    /// The usable checks, one per known subject. A bad one is dropped so it never blocks logging the food.
    static func checks(_ raw: Any?) -> [FoodCheck]? {
        guard let rows = raw as? [[String: Any]] else { return nil }
        var seen = Set<String>()
        let checks = rows.prefix(8).compactMap { row -> FoodCheck? in
            guard let about = row["about"] as? String, FoodWatch.all.contains(where: { $0.subject == about }),
                  let level = (row["level"] as? String).flatMap(FoodCheck.Level.init(rawValue:)),
                  let reason = (row["reason"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !reason.isEmpty,
                  seen.insert(about).inserted else { return nil }
            // A long reason is cut, not refused: losing a gluten mark is worse than losing the end of a sentence.
            return FoodCheck(about: about, level: level, reason: String(reason.prefix(FoodCheck.maximumReason)))
        }
        return checks.isEmpty ? nil : checks
    }
    /// The portion groups in one stored order, or nil for anything else: a bad value leaves the food ungrouped and never blocks logging it.
    static func groups(_ raw: Any?) -> [String]? {
        guard let names = raw as? [String], Set(names).count == names.count, names.allSatisfy({ FoodGroup(rawValue: $0) != nil }) else { return nil }
        return FoodGroup.allCases.map(\.rawValue).filter(names.contains)
    }
    static func number(_ value: Any?) -> Double? {
        guard let value = value as? NSNumber, CFGetTypeID(value) != CFBooleanGetTypeID(), value.doubleValue.isFinite else { return nil }
        return value.doubleValue
    }
}
