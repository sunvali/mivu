import UIKit
import Foundation
import Testing
@testable import Mivu

@Suite struct PortionsTests {
    private let sizes = TrackingPlan.defaultSizes
    private func food(carbs: Double? = 1, protein: Double? = 13, fat: Double? = 10, groups: [String]? = nil) -> FoodItem {
        var item = FoodItem(name: "Synthetic eggs", quantity: 2, unit: "piece", nutrition: NutritionValues(kcal: 143, carbs: carbs, protein: protein, fat: fat))
        item.groups = groups
        return item
    }
    private func goal(_ plan: TrackingPlan? = nil) -> GoalRecord {
        var goal = GoalRecord(effectiveLocalDate: "2026-11-30", timeZoneID: "Asia/Jerusalem", targets: NutritionValues(kcal: 1800), goalWeightKg: nil, exerciseCreditEnabled: false)
        goal.plan = plan
        return goal
    }

    // MARK: Calculation

    @Test func groupedFoodCountsOnlyInItsGroups() {
        #expect(Portions.used([food(groups: ["protein"])], sizes: sizes) == PortionValues(carb: 0, protein: 1, fat: 0))
    }

    @Test func foodWithoutGroupsCountsFromItsGrams() {
        #expect(Portions.used([food()], sizes: sizes) == PortionValues(carb: 1.0 / 15, protein: 1, fat: 2))
    }

    @Test func freeFoodCountsNothing() {
        #expect(Portions.used([food(groups: [])], sizes: sizes) == PortionValues(carb: 0, protein: 0, fat: 0))
    }

    @Test func unknownGroupAndUnknownNutrientCountNothing() {
        #expect(Portions.used([food(carbs: 30, groups: ["carb", "dairy"])], sizes: sizes) == PortionValues(carb: 2, protein: 0, fat: 0))
        #expect(Portions.used([food(carbs: nil, groups: ["carb"])], sizes: sizes).carb == 0)
    }

    @Test func missingSizeCountsNothingInsteadOfDividingByZero() {
        #expect(Portions.used([food(groups: ["protein"])], sizes: PortionValues(carb: 15, protein: nil, fat: 5)).protein == 0)
    }

    @Test func aSmallerSizeMakesMorePortions() {
        let used = Portions.used([food(groups: ["protein"])], sizes: PortionValues(carb: 15, protein: 7, fat: 5))
        #expect(Portions.shown(used.protein ?? 0) == "2")
    }

    @Test func portionsShowToTheNearestHalf() {
        #expect(Portions.shown(0.24) == "0")
        #expect(Portions.shown(0.25) == "½")
        #expect(Portions.shown(1.5) == "\u{2066}1½\u{2069}")
        #expect(Portions.shown(3) == "3")
    }

    /// Hebrew reads right to left, and a bare "6½" there shows as "½6".
    @Test func aHalfStaysAfterItsNumberInHebrew() {
        let style = NSMutableParagraphStyle(); style.baseWritingDirection = .rightToLeft
        for text in [Portions.shown(6.5), "נותרו \(Portions.shown(6.5))", CoachReplyLines.plain("נותרו 6½ פחמימות היום")] {
            let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.paragraphStyle: style]))
            func x(_ part: String) -> CGFloat { CTLineGetOffsetForStringIndex(line, (text as NSString).range(of: part).location, nil) }
            #expect(x("6") < x("½"), "6½ must not read as ½6")
        }
    }

    @Test func totalsAddBeforeRounding() {
        let small = food(carbs: 4.5, groups: ["carb"])
        var other = small; other.id = UUID()
        #expect(Portions.shown(Portions.used([small], sizes: sizes).carb ?? 0) == "½")
        #expect(Portions.shown(Portions.used([small, other], sizes: sizes).carb ?? 0) == "½")
    }

    @Test func lineNamesEachGroupThatShows() {
        #expect(Portions.line(PortionValues(carb: 1, protein: 2, fat: 0.5)) == "2 protein · 1 carb · ½ fat")
        #expect(Portions.line(PortionValues(carb: 0.1, protein: 0, fat: 0)) == nil)
    }

    // MARK: Plan

    @Test func suggestedBudgetAddsUpToTheCalorieGoal() {
        // 45% of energy from carb portions (80 kcal each), 40% from protein (140) and 15% from fat (45): 800 + 700 + 270 = 1,770 of 1,800 kcal.
        #expect(TrackingPlan.suggestedBudget(NutritionValues(kcal: 1800, carbs: 200, protein: 130, fat: 60), sizes: sizes) == PortionValues(carb: 10, protein: 5, fat: 6))
        #expect(TrackingPlan.suggestedBudget(NutritionValues(kcal: 1540, carbs: 142, protein: 128, fat: 51), sizes: sizes) == PortionValues(carb: 8.5, protein: 4.5, fat: 5),
                "never the 10 protein, 9.5 carb and 10 fat that gram targets alone would give")
        // A smaller protein portion holds less energy, so more of them fit.
        #expect(TrackingPlan.suggestedBudget(NutritionValues(kcal: 1800), sizes: PortionValues(carb: 15, protein: 6.5, fat: 5)).protein == 10.5)
    }

    @Test func withoutACalorieGoalTheBudgetDividesGramTargetsBySizes() {
        #expect(TrackingPlan.suggestedBudget(NutritionValues(carbs: 90, protein: 65, fat: 15), sizes: sizes) == PortionValues(carb: 6, protein: 5, fat: 3))
        #expect(TrackingPlan.suggestedBudget(NutritionValues(carbs: 100), sizes: sizes) == PortionValues(carb: 6.5, protein: nil, fat: nil))
    }

    @Test func turningOnKeepsAnEarlierBudgetAndFillsAnEmptyOne() {
        var earlier = TrackingPlan(kind: "calories", budget: PortionValues(carb: 4, protein: 4, fat: 2))
        earlier.turnOn(targets: NutritionValues(carbs: 90, protein: 65, fat: 15))
        #expect(earlier.isPortions)
        #expect(earlier.budget == PortionValues(carb: 4, protein: 4, fat: 2))
        var fresh = TrackingPlan(kind: "calories")
        fresh.turnOn(targets: NutritionValues(carbs: 90, protein: 65, fat: 15))
        #expect(fresh.budget == PortionValues(carb: 6, protein: 5, fat: 3))
        #expect(fresh.sizes == TrackingPlan.defaultSizes)
    }

    @Test func onlyAGoalSetToPortionsShowsPortionsAndTheSwitch() {
        // Views and the Portions | Grams switch read `portionPlan`: nil means the person sees nothing of this feature.
        #expect(goal().portionPlan == nil)
        #expect(goal(TrackingPlan(kind: "calories", budget: PortionValues(carb: 6, protein: 5, fat: 3))).portionPlan == nil, "switched back to calories and grams")
        #expect(goal(TrackingPlan(kind: "points")).portionPlan == nil)
        #expect(goal(TrackingPlan(kind: "portions")).portionPlan != nil)
    }

    // MARK: Stored data

    @Test func goalAndFoodSavedBeforePortionsStillDecode() throws {
        let oldGoal = #"{"id":"00000000-0000-0000-0000-000000000001","effectiveLocalDate":"2026-11-30","timeZoneID":"Asia/Jerusalem","revision":1,"targets":{"kcal":1800},"exerciseCreditEnabled":false}"#
        #expect(try JSONDecoder().decode(GoalRecord.self, from: Data(oldGoal.utf8)).plan == nil)
        let oldFood = #"{"id":"00000000-0000-0000-0000-000000000001","name":"Synthetic bread","quantity":2,"unit":"slice","nutrition":{"kcal":160},"provenance":"estimate","reference":"r","uncertain":true,"nutrientSources":{}}"#
        #expect(try JSONDecoder().decode(FoodItem.self, from: Data(oldFood.utf8)).groups == nil)
    }

    @Test func planFromANewerBuildLoadsAsCalories() throws {
        let newer = #"{"kind":"points","budget":{},"sizes":{"carb":15,"protein":13,"fat":5}}"#
        let plan = try JSONDecoder().decode(TrackingPlan.self, from: Data(newer.utf8))
        #expect(plan.kind == "points")
        #expect(!plan.isPortions)
        #expect(throws: Never.self) { try validateGoalFields(goal(plan)) }
    }

    @Test func goalWithoutAPlanEncodesNoKey() throws {
        #expect(!String(decoding: try JSONEncoder().encode(goal()), as: UTF8.self).contains("plan"))
    }

    @Test func invalidPlansAndGroupsAreRejected() {
        func plan(_ change: (inout TrackingPlan) -> Void) -> GoalRecord { var plan = TrackingPlan(kind: "portions"); change(&plan); return goal(plan) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.protein = 0 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.carb = 1001 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.sizes.fat = nil }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.budget.carb = -1 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.budget.fat = 101 }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.kind = "" }) }
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(plan { $0.kind = String(repeating: "k", count: 41) }) }
        #expect(throws: Never.self) { try validateGoalFields(plan { $0.budget = PortionValues(carb: 6, protein: 5, fat: 3) }) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food(groups: Array(repeating: "carb", count: 9))]) }
        #expect(throws: DiaryError.invalidData) { try validateItems([food(groups: [""])]) }
        #expect(throws: Never.self) { try validateItems([food(groups: ["carb", "dairy"])]) }
    }

    // MARK: Pip's tools

    private func call(_ name: String, _ arguments: String) -> CoachToolCall {
        CoachToolCall(id: name, callID: name, name: name, namespace: "mivu", arguments: arguments)
    }
    private func logged(_ groups: String) throws -> [FoodItem] {
        let arguments = #"{"target_local_date":"2027-01-15","items":[{"name":"Synthetic eggs","quantity":2,"unit":"piece","kcal":143,"carbs":1,"protein":13,"fat":10,"groups":\#(groups)}]}"#
        guard case .write(.food(_, let items, _, _, _)) = try CoachTools.parse(call("log_food", arguments), meals: [], evidence: [:], receipts: []) else { throw CoachError.invalidTool }
        return items
    }
    private func goalsEdit(_ plan: String) throws -> CoachPlanEdit? {
        let arguments = #"{"effective_local_date":"2027-01-15","targets":[],"plan":\#(plan)}"#
        guard case .write(.manual(.goals(_, _, _, _, _, _, let edit), _)) = try CoachTools.parse(call("set_goals", arguments), meals: [], evidence: [:], receipts: []) else { throw CoachError.invalidTool }
        return edit
    }

    @Test func loggedFoodKeepsItsGroups() throws {
        #expect(try logged(#"["protein"]"#)[0].groups == ["protein"])
        #expect(try logged(#"["fat","carb"]"#)[0].groups == ["carb", "fat"], "stored in one order whatever the model sends")
        #expect(try logged("[]")[0].groups == [], "an empty list is a free food")
    }

    @Test func badGroupsNeverBlockLoggingTheFood() throws {
        for bad in [#"["dairy"]"#, #""protein""#, #"["carb","carb"]"#, #"["carb","protein","fat","carb","protein","fat","carb","protein","fat"]"#, "null", "7"] {
            let items = try logged(bad)
            #expect(items.count == 1 && items[0].groups == nil, "\(bad) leaves the food ungrouped")
        }
    }

    @Test func toolsCarryGroupsOnlyForAPortionsGoal() throws {
        let base = String(decoding: try CoachTools.declarations(), as: UTF8.self)
        #expect(!base.contains("\"groups\"") && !base.contains("\"plan\""), "The contract shared with other ports is unchanged")
        let grams = String(decoding: try CoachTools.declarations(checking: []), as: UTF8.self)
        #expect(!grams.contains("\"groups\"") && grams.contains("\"plan\""), "Pip can switch portions on for a person who tracks grams")
        let root = try #require(JSONSerialization.jsonObject(with: CoachTools.declarations(checking: [], portions: true)) as? [String: Any])
        let tools = try #require(root["tools"] as? [[String: Any]])
        func properties(_ name: String) throws -> [String: Any] {
            let tool = try #require(tools.first { $0["name"] as? String == name }), parameters = try #require(tool["parameters"] as? [String: Any])
            return try #require(parameters["properties"] as? [String: Any])
        }
        let items = try #require(properties("log_food")["items"] as? [String: Any]), food = try #require(items["items"] as? [String: Any])
        #expect((food["properties"] as? [String: Any])?["groups"] != nil)
        #expect(try properties("edit_item")["groups"] != nil)
        #expect(try properties("append_food")["items"] != nil)
    }

    @Test func correctingOnlyTheGroupsIsAValidEdit() throws {
        var cheese = food(groups: nil); cheese.id = UUID()
        let meal = CoachContext.Meal(id: UUID(), dayID: UUID(), revision: 3, eatenAt: Date(timeIntervalSinceReferenceDate: 800_000_000), timePrecision: .dateOnly, items: [cheese], photos: [])
        func edit(_ extra: String) throws -> FoodItem {
            guard case .write(.manual(.item(_, let item, _, _, _, _, _), _)) = try CoachTools.parse(call("edit_item", #"{"meal_id":"\#(meal.id)","item_id":"\#(cheese.id)","expected_revision":3\#(extra)}"#), meals: [meal], evidence: [:], receipts: []) else { throw CoachError.invalidTool }
            return item
        }
        #expect(try edit(#","groups":["protein"]"#).groups == ["protein"])
        #expect(try edit(#","groups":[]"#).groups == [])
        #expect(throws: CoachError.invalidArguments) { try edit("") }
        #expect(throws: CoachError.invalidArguments) { try edit(#","groups":["dairy"]"#) }
    }

    @Test func goalsEditCarriesAPlanPatch() throws {
        #expect(try goalsEdit(#"{"kind":"portions"}"#) == CoachPlanEdit(kind: "portions"))
        let full = try goalsEdit(#"{"kind":"portions","budget":[{"group":"carb","value":6},{"group":"fat","value":null}],"sizes":[{"group":"protein","value":7}]}"#)
        #expect(full == CoachPlanEdit(kind: "portions", budget: [CoachPortionEdit(group: .carb, value: 6), CoachPortionEdit(group: .fat, value: nil)], sizes: [CoachPortionEdit(group: .protein, value: 7)]))
    }

    @Test func badPlansAreRejected() {
        for bad in [#"{"kind":"points"}"#, #"{}"#, #"{"sizes":[{"group":"protein","value":0}]}"#, #"{"sizes":[{"group":"protein","value":null}]}"#,
                    #"{"budget":[{"group":"carb","value":-1}]}"#, #"{"budget":[{"group":"carb","value":101}]}"#, #"{"budget":[{"group":"dairy","value":2}]}"#,
                    #"{"budget":[{"group":"carb","value":2},{"group":"carb","value":3}]}"#, #"{"kind":"portions","extra":1}"#] {
            #expect(throws: CoachError.invalidArguments, "\(bad)") { try goalsEdit(bad) }
        }
    }

    // MARK: Pip's instructions

    @Test func onlyAPortionsGoalGetsPortionRules() throws {
        #expect(TrackingPlan.instruction(nil) == nil)
        #expect(TrackingPlan.instruction(goal()) == nil)
        #expect(TrackingPlan.instruction(goal(TrackingPlan(kind: "calories", budget: PortionValues(carb: 6)))) == nil)
        let rules = try #require(TrackingPlan.instruction(goal(TrackingPlan(kind: "portions", budget: PortionValues(carb: 6, protein: 5, fat: nil)))))
        #expect(rules.hasPrefix("Portions:"))
        #expect(rules.contains("groups") && rules.contains("13 g of protein") && rules.contains("15 g of carbs") && rules.contains("5 g of fat"))
        #expect(rules.contains("carb 6") && rules.contains("protein 5") && rules.contains("fat no number"))
        #expect(rules.contains("insulin") && rules.contains("dayLeft"))
    }

    @Test func stableRulesLetPipSwitchThePlanAndReadADietitiansPlan() {
        #expect(CoachEngine.stableRules.contains("plan with set_goals"))
        #expect(CoachEngine.stableRules.contains("only after they agree"))
    }

    // MARK: What the person reads

    @Test func tileCaptionSaysWhatIsLeftOrOver() {
        #expect(Portions.caption(used: 3, budget: 5) == "2 left")
        #expect(Portions.caption(used: 3.2, budget: 5) == "2 left", "left follows the number shown, not the raw sum")
        #expect(Portions.caption(used: 3.5, budget: 3) == "½ over")
        #expect(Portions.caption(used: 3, budget: 3) == "0 left")
        #expect(Portions.caption(used: 3, budget: nil) == nil)
        #expect(Portions.isOver(used: 3.5, budget: 3) && !Portions.isOver(used: 3, budget: 3) && !Portions.isOver(used: 9, budget: nil))
    }

    @Test func whatIsLeftFollowsTheBudgetShown() {
        #expect(Portions.spoken(.carb, used: 8, budget: 1.25) == "Carb portions, 8 of \u{2066}1½\u{2069}, \u{2066}6½\u{2069} over")
        #expect(Portions.caption(used: 1.5, budget: 1.25) == "0 left" && !Portions.isOver(used: 1.5, budget: 1.25), "1½ of 1½ is not over")
        #expect(Portions.caption(used: 1, budget: 1.2) == "0 left")
        let pip = CoachPortions(meal: nil, used: PortionValues(carb: 8, protein: 1, fat: 3), budget: PortionValues(carb: 1.25, protein: 5, fat: nil))
        #expect(pip.dayLeft == PortionValues(carb: -6.5, protein: 4, fat: nil), "Pip reads the numbers on screen")
    }

    @Test func tileReadsAsOneSentence() {
        #expect(Portions.spoken(.fat, used: 3.5, budget: 3) == "Fat portions, \u{2066}3½\u{2069} of 3, ½ over")
        #expect(Portions.spoken(.protein, used: 1, budget: nil) == "Protein portions, 1", "no plural to get wrong for one or a half")
    }

    @Test func aFoodsPillsNameWhatItCost() {
        #expect(Portions.pills(groups: ["protein"], nutrition: NutritionValues(carbs: 1, protein: 13, fat: 10), sizes: sizes) == [.counted(.protein, "1")])
        #expect(Portions.pills(groups: [], nutrition: NutritionValues(carbs: 8), sizes: sizes) == [.free])
        #expect(Portions.pills(groups: nil, nutrition: NutritionValues(carbs: 30, protein: 2, fat: 5), sizes: sizes) == [.counted(.carb, "2"), .counted(.fat, "1")], "a food never grouped counts from its grams")
        #expect(Portions.pills(groups: ["carb"], nutrition: NutritionValues(carbs: 2), sizes: sizes).isEmpty, "a count that shows as zero has no pill")
    }

    // MARK: Fixing a count by hand

    @Test func chipsToggleGroupsAndFreeClearsThem() {
        #expect(Portions.toggling(.protein, in: nil) == ["protein"])
        #expect(Portions.toggling(.fat, in: ["protein"]) == ["protein", "fat"])
        #expect(Portions.toggling(.protein, in: ["carb"]) == ["protein", "carb"], "kept in one order")
        #expect(Portions.toggling(.protein, in: ["protein"]) == [], "deselecting the last group leaves a free food")
        #expect(Portions.toggling(.carb, in: []) == ["carb"])
    }

    @Test func handEditSavesGroupsAndARenameOrAmountChangeKeepsThem() async throws {
        let root = URL.temporaryDirectory.appending(path: "Portions-" + UUID().uuidString); defer { try? FileManager.default.removeItem(at: root) }
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let store = DiaryStore(directory: root, currentTime: { now })
        let profile = DiaryProfile(name: "Synthetic owner")
        _ = try await store.createProfile(profile)
        let day = try await store.startDay(at: now)
        let meal = try await capturedMeal(store, text: "Synthetic cheese", photos: [], reviewFirst: false, dayID: day.id, at: now)
        let cheese = FoodItem(name: "Synthetic cheese", quantity: 40, unit: "g", nutrition: NutritionValues(kcal: 161, carbs: 1, protein: 10, fat: 13))
        try await store.applyAnalysis(AnalysisOutput(profileID: profile.id, mealID: meal.id, submissionID: meal.submissions[0].id, baseRevision: 0, items: [cheese]), expectedProfileID: profile.id)
        func saved() async throws -> FoodItem { try #require(try await store.snapshotForExport().meals.first?.items.first) }
        func edit(_ change: (inout FoodItem) -> Void) async throws {
            let previous = try await saved(); var item = previous; change(&item)
            let revision = try #require(try await store.snapshotForExport().meals.first?.revision)
            try await store.editItem(mealID: meal.id, item: item.droppingChecks(ifRenamedFrom: previous), explicitNutrients: [], expectedRevision: revision, expectedProfileID: profile.id)
        }
        #expect(try await saved().groups == nil)
        try await edit { $0.groups = ["protein"] }
        #expect(try await saved().groups == ["protein"])
        try await edit { $0.name = "Synthetic cheddar" }
        try await edit { $0.quantity = 80 }
        let final = try await saved()
        #expect(final.groups == ["protein"] && final.name == "Synthetic cheddar" && final.quantity == 80)
        try await edit { $0.groups = [] }
        #expect(try await saved().groups == [])
    }

    // MARK: Found in review

    @Test func aTinyPortionSizeIsRejectedAndAHugeCountNeverCrashes() throws {
        var tiny = TrackingPlan(kind: "portions"); tiny.sizes.fat = 0.05
        #expect(throws: DiaryError.invalidData) { try validateGoalFields(goal(tiny)) }
        #expect(throws: CoachError.invalidArguments) { try goalsEdit(#"{"sizes":[{"group":"fat","value":1e-320}]}"#) }
        #expect(!GoalEditorValues.validSize("0.05") && GoalEditorValues.validSize("0.1"))
        #expect(Portions.shown(.infinity) == "0" && Portions.shown(.nan) == "0")
        #expect(!Portions.shown(1e300).isEmpty)
    }

    @Test func anotherDaysMealOrCardNeverUsesTodaysPlan() {
        let today = UUID(), earlier = UUID(), plan = TrackingPlan(kind: "portions")
        #expect(Portions.plan(plan, forDay: today, activeDay: today) == plan)
        #expect(Portions.plan(plan, forDay: earlier, activeDay: today) == nil, "an earlier day shows what it was logged under, never today's portions")
        #expect(Portions.plan(plan, forDay: nil, activeDay: today) == nil)
        #expect(Portions.plan(plan, forDay: nil, activeDay: nil) == nil)
    }
}
