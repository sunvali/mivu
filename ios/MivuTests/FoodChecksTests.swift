import Foundation
import Testing
@testable import Mivu

@Suite struct FoodChecksTests {
    private func food(_ checks: [FoodCheck]? = nil) -> FoodItem {
        var item = FoodItem(name: "Synthetic bread", quantity: 2, unit: "slice", nutrition: NutritionValues(kcal: 160))
        item.checks = checks
        return item
    }
    private let gluten = FoodCheck(about: "gluten", level: .contains, reason: "Bread is usually made with wheat.")

    // MARK: Model

    @Test func foodSavedBeforeChecksStillDecodes() throws {
        let old = #"{"id":"00000000-0000-0000-0000-000000000001","name":"Synthetic bread","quantity":2,"unit":"slice","nutrition":{"kcal":160},"provenance":"estimate","reference":"r","uncertain":true,"nutrientSources":{}}"#
        #expect(try JSONDecoder().decode(FoodItem.self, from: Data(old.utf8)).checks == nil)
    }

    @Test func checkRoundTripsAndUncheckedFoodEncodesNoKey() throws {
        let saved = try JSONDecoder().decode(FoodItem.self, from: JSONEncoder().encode(food([gluten])))
        #expect(saved.checks == [gluten])
        #expect(!String(decoding: try JSONEncoder().encode(food()), as: UTF8.self).contains("checks"))
    }

    @Test func strictWatchWinsWhenBothChipsAreOn() {
        #expect(FoodWatch.active(["Gluten-free", "Vegan", "Celiac"]) == [FoodWatch(tag: "Celiac", subject: "gluten", strict: true)])
        #expect(FoodWatch.active(["Gluten-free"]) == [FoodWatch(tag: "Gluten-free", subject: "gluten", strict: false)])
        #expect(FoodWatch.active(["Vegan", "Nut allergy"]).isEmpty)
    }

    @Test func labelsNeverPromiseSafety() {
        #expect(FoodCheck(about: "gluten", level: .contains, reason: "r").label == "Contains gluten")
        #expect(FoodCheck(about: "gluten", level: .may, reason: "r").label == "May contain gluten")
        #expect(FoodCheck(about: "gluten", level: .notExpected, reason: "r").label == "No gluten expected")
        #expect(FoodCheck(about: "a later allergen", level: .contains, reason: "r").label == nil, "An unknown subject shows nothing")
    }

    @Test func oversizedChecksAreInvalid() {
        #expect(throws: Never.self) { try validateItems([food([gluten])]) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food([FoodCheck(about: "gluten", level: .may, reason: String(repeating: "x", count: 201))])]) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food(Array(repeating: gluten, count: 9))]) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food([FoodCheck(about: "gluten", level: .may, reason: "")])]) }
    }

    @Test func chipsLiveBesideMissingOnboardingAnswers() throws {
        var profile = DiaryProfile(name: "Synthetic")
        #expect(profile.dietTags.isEmpty)
        profile.dietTags = ["Celiac"]
        #expect(profile.about == nil && profile.dietTags == ["Celiac"])
        let restored = try JSONDecoder().decode(DiaryProfile.self, from: JSONEncoder().encode(profile))
        #expect(restored.dietTags == ["Celiac"])

        profile.about = ProfileAbout(heightCm: 170, birthYear: 1990, dietTags: ["Vegan"])
        #expect(profile.dietTags == ["Vegan"], "Onboarding answers are the home once they exist")
        profile.dietTags = ["Vegan", "Gluten-free"]
        #expect(profile.about?.dietTags == ["Vegan", "Gluten-free"])
    }

    // MARK: Pip's tools

    private func call(_ name: String, _ arguments: String) -> CoachToolCall {
        CoachToolCall(id: name, callID: name, name: name, namespace: "mivu", arguments: arguments)
    }
    private func logged(_ checks: String) throws -> [FoodItem] {
        let arguments = #"{"target_local_date":"2027-01-15","items":[{"name":"Synthetic bread","quantity":2,"unit":"slice","kcal":160,"carbs":30,"protein":6,"fat":2,"checks":\#(checks)}]}"#
        guard case .write(.food(_, let items, _, _, _)) = try CoachTools.parse(call("log_food", arguments), meals: [], evidence: [:], receipts: []) else { throw CoachError.invalidTool }
        return items
    }

    @Test func loggedFoodKeepsItsCheck() throws {
        #expect(try logged(#"[{"about":"gluten","level":"contains","reason":"Bread is usually made with wheat."}]"#)[0].checks == [gluten])
        #expect(try logged("null")[0].checks == nil)
    }

    @Test func badCheckNeverBlocksLoggingTheFood() throws {
        for bad in [#"[{"about":"peanuts","level":"contains","reason":"r"}]"#, #"[{"about":"gluten","level":"safe","reason":"r"}]"#,
                    #"[{"about":"gluten","level":"may","reason":"  "}]"#, #"[{"level":"may"}]"#, #""gluten""#] {
            let items = try logged(bad)
            #expect(items[0].name == "Synthetic bread" && items[0].checks == nil, "\(bad)")
        }
        let long = try logged(#"[{"about":"gluten","level":"contains","reason":"\#(String(repeating: "x", count: 300))"},{"about":"gluten","level":"none","reason":"second"}]"#)
        #expect(long[0].checks?.count == 1 && long[0].checks?[0].level == .contains && long[0].checks?[0].reason.count == 200, "A long reason is cut and one check per subject is kept")
    }

    @Test func toolsCarryChecksOnlyForAWatchedProfile() throws {
        let base = String(decoding: try CoachTools.declarations(), as: UTF8.self)
        #expect(!base.contains("\"checks\"") && !base.contains("diet_on"), "The contract shared with other ports is unchanged")
        let unwatched = String(decoding: try CoachTools.declarations(checking: []), as: UTF8.self)
        #expect(!unwatched.contains("\"checks\"") && unwatched.contains("diet_on"), "Pip can switch a chip on for a person who has none")
        let root = try #require(JSONSerialization.jsonObject(with: CoachTools.declarations(checking: ["gluten"])) as? [String: Any])
        let tools = try #require(root["tools"] as? [[String: Any]])
        func properties(_ name: String) throws -> [String: Any] {
            let tool = try #require(tools.first { $0["name"] as? String == name }), parameters = try #require(tool["parameters"] as? [String: Any])
            return try #require(parameters["properties"] as? [String: Any])
        }
        let items = try #require(properties("log_food")["items"] as? [String: Any]), food = try #require(items["items"] as? [String: Any])
        #expect((food["properties"] as? [String: Any])?["checks"] != nil)
        #expect(try properties("edit_item")["checks"] != nil)
        let chips = try #require(properties("update_preferences")["diet_on"] as? [String: Any])
        #expect(((chips["items"] as? [String: Any])?["enum"] as? [String])?.contains("Celiac") == true)
    }

    @Test func correctingOnlyTheCheckIsAValidEdit() throws {
        var bread = food([gluten]); bread.id = UUID()
        let meal = CoachContext.Meal(id: UUID(), dayID: UUID(), revision: 3, eatenAt: Date(timeIntervalSinceReferenceDate: 800_000_000), timePrecision: .dateOnly, items: [bread], photos: [])
        func edit(_ extra: String) throws -> CoachCommand {
            try CoachTools.parse(call("edit_item", #"{"meal_id":"\#(meal.id)","item_id":"\#(bread.id)","expected_revision":3\#(extra)}"#), meals: [meal], evidence: [:], receipts: [])
        }
        guard case .write(.manual(.item(_, let item, _, _, _, _, _), _)) = try edit(#","checks":[{"about":"gluten","level":"none","reason":"It was gluten-free bread."}]"#) else { Issue.record("not an item edit"); return }
        #expect(item.checks == [FoodCheck(about: "gluten", level: .notExpected, reason: "It was gluten-free bread.")])
        #expect(throws: CoachError.invalidArguments) { try edit("") }
        #expect(throws: CoachError.invalidArguments) { try edit(#","checks":[{"about":"gluten","level":"contains","reason":"Bread is usually made with wheat."}]"#) }
        func renamed(_ extra: String) throws -> FoodItem? {
            guard case .write(.manual(.item(_, let item, _, _, _, _, _), _)) = try edit(#","name":"Synthetic rye toast"\#(extra)"#) else { return nil }
            return item
        }
        #expect(try renamed("")?.checks == nil, "A rename without checks leaves the food unchecked")
        #expect(try renamed(#","checks":[{"about":"gluten","level":"contains","reason":"Bread is usually made with wheat."}]"#)?.checks == [gluten], "Checks sent with a rename stand, even unchanged")
    }

    @Test func chipSwitchNamesOnlyKnownChips() throws {
        func parse(_ fields: String) throws -> CoachCommand {
            try CoachTools.parse(call("update_preferences", #"{"expected_diary_revision":4,\#(fields)}"#), meals: [], evidence: [:], receipts: [])
        }
        guard case .write(.manual(.preferences(nil, nil, 4, let on, let off), _)) = try parse(#""diet_on":["Celiac"],"diet_off":["Gluten-free"]"#) else { Issue.record("not a preference edit"); return }
        #expect(on == ["Celiac"] && off == ["Gluten-free"])
        #expect(throws: CoachError.invalidArguments) { try parse(#""diet_on":["Pregnant or breastfeeding"]"#) }
        #expect(throws: CoachError.invalidArguments) { try parse(#""diet_on":["Celiac"],"diet_off":["Celiac"]"#) }
        #expect(throws: CoachError.invalidArguments) { try parse(#""diet_on":[]"#) }
    }

    @Test func renamingAFoodDropsItsCheckButAnAmountChangeKeepsIt() throws {
        let bread = food([gluten])
        var renamed = bread; renamed.name = "Synthetic rice cake"
        #expect(renamed.droppingChecks(ifRenamedFrom: bread).checks == nil)
        var more = bread; more.quantity = 3; more.nutrition = bread.nutrition.scaled(by: 1.5)
        #expect(try diaryCorrectedItem(more.droppingChecks(ifRenamedFrom: bread), previous: bread, explicitNutrients: ["kcal"]).checks == [gluten])
        var mine = bread; mine.checks = [FoodCheck(about: "gluten", level: .notExpected, reason: "", confirmed: true)]
        let marked = try diaryCorrectedItem(mine, previous: bread, explicitNutrients: [])
        #expect(marked.checks == mine.checks && marked.checks?[0].shownReason == "You marked this yourself.", "A level set by hand needs no reason")
        #expect(marked.nutrition == bread.nutrition && marked.provenance == bread.provenance, "Marking by hand changes nothing else")
    }

    // MARK: Pip's instructions

    @Test func onlyAWatchedProfileGetsFoodCheckRules() throws {
        #expect(FoodWatch.instruction(["Vegan", "Nut allergy"]) == nil)
        let strict = try #require(FoodWatch.instruction(["Celiac", "Gluten-free"]))
        #expect(strict.contains("for celiac disease, strict") && strict.contains("may: food that often hides gluten") && strict.contains("Assumed your gluten-free version"))
        #expect(!strict.contains("Never use may"), "The stricter chip decides when both are on")
        let relaxed = try #require(FoodWatch.instruction(["Gluten-free"]))
        #expect(relaxed.contains("Never use may for this person") && relaxed.contains("saved preferences say") && relaxed.contains("set checks to null"))
        #expect(strict.contains("Every food must carry this check") && strict.contains("known only from a photo never gets that assumption"))
        #expect(strict.contains("is contains, unless they said it was gluten-free") && strict.contains("saved preferences say"), "Nobody is assumed to eat gluten-free versions before they say so")
        for text in [strict, relaxed] {
            #expect(text.contains("never write or say that a food is safe") && text.contains("Never ask a question about a food check"))
            #expect(text.contains("If it was gluten-free, tell me and I'll remember") && text.contains("only while neither their saved preferences nor a recent meal shows their answer"))
            #expect(text.contains("that the pizza was gluten-free or regular") && text.contains("unless that subject's rules say to leave a food unmarked"), "An answer is recorded, so the promise to remember holds")
            #expect(text.contains("get_progress returns exposures"))
            #expect(text.contains("confirmed true was set by the person") && text.contains("When edit_item changes a food's name, send fresh checks"))
        }
    }
}
