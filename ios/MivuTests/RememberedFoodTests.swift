import Foundation
import Testing
@testable import Mivu

struct RememberedFoodTests {
    private func value(_ name: String, _ kcal: Double, per quantity: Double = 1, _ unit: String) -> RememberedFood {
        RememberedFood(name: name, kcal: kcal, per: quantity, unit: unit)!
    }
    private func item(_ name: String, _ quantity: Double, _ unit: String, _ kcal: Double? = 220) -> FoodItem {
        FoodItem(name: name, quantity: quantity, unit: unit, nutrition: NutritionValues(kcal: kcal, carbs: 44, protein: 8, fat: 2), provenance: .estimate, reference: "Synthetic")
    }

    @Test(arguments: [
        ("Bread", "Bread", "slice"), ("bread", "Breads", "slices"), ("Bread", "Slice of bread", "slice"),
        ("לחם", "פרוסת לחם", "פרוסות"), ("Pan", "Panes", "rebanadas"), ("Хлеб", "Ломтик хлеба", "ломтика"), ("Bread", "Bread", "slice (30 g)"),
    ])
    func twoSlicesOfTheSameFoodUseTheValue(_ kept: String, _ logged: String, _ unit: String) throws {
        let applied = try #require(value(kept, 80, "slice").applied(to: item(logged, 2, unit)))
        #expect(applied.nutrition.kcal == 160 && applied.name == logged && applied.quantity == 2 && applied.remembered == true)
        #expect(applied.nutritionBasis?.kcal == 80 && applied.nutrientSources["kcal"] == .user && applied.nutrientSources["carbs"] == .estimate)
    }

    @Test(arguments: ["Banana bread", "Rye bread", "Bread and butter", "Breadsticks", "לחם", "Bread pudding"])
    func anotherFoodKeepsItsEstimate(_ logged: String) { #expect(value("Bread", 80, "slice").applied(to: item(logged, 2, "slice")) == nil) }

    @Test func anAmountTheValueCannotCountKeepsTheEstimate() {
        #expect(value("Bread", 265, per: 100, "g").applied(to: item("Bread", 2, "slice")) == nil)
        #expect(value("Bread", 80, "slice").applied(to: item("Bread", 60, "g")) == nil)
        #expect(value("Oat milk", 45, per: 100, "ml").applied(to: item("Oat milk", 100, "g")) == nil)
        #expect(value("Oat milk", 45, per: 100, "ml").applied(to: item("Oat milk", 1, "cup")) == nil)
        #expect(value("Bread", 80, "slice").applied(to: item("Bread", 0, "slice")) == nil)
    }

    @Test(arguments: [(200.0, "ml", 90.0), (0.5, "l", 225), (2, "tbsp", 13.5), (200, "מ״ל", 90)])
    func volumesConvert(_ quantity: Double, _ unit: String, _ kcal: Double) {
        #expect(value("Oat milk", 45, per: 100, "ml").applied(to: item("Oat milk", quantity, unit))?.nutrition.kcal == kcal)
    }

    @Test func amountsAreKeptPerOneServingOrPerHundred() {
        #expect(value("Bread", 160, per: 2, "slices").kcal == 80 && value("Bread", 160, per: 2, "slices").unit == "slice")
        #expect(value("Milk", 120, per: 250, "ml").kcal == 48 && value("Rice", 1300, per: 1, "kg").kcal == 130 && value("Rice", 1300, per: 1, "kg").unit == "g")
        #expect(value("Oil", 120, "tablespoon").unit == "tbsp" && value("Oil", 120, "tbsp").kcal == 120)
        #expect(value("Bread", 250, per: 3, "slice").applied(to: item("Bread", 3, "slice"))?.nutrition.kcal == 250)
        let broken: [(String, Double, Double, String)] = [("", 80, 1, "slice"), ("Bread", -1, 1, "slice"), ("Bread", 80, 0, "slice"), ("Bread", 80, 1, " "), ("Bread", .nan, 1, "slice")]
        for (name, kcal, quantity, unit) in broken {
            #expect(RememberedFood(name: name, kcal: kcal, per: quantity, unit: unit) == nil)
        }
    }

    @Test func eggsAreTheSameHoweverOneIsCounted() {
        for unit in ["piece", "medium", "egg", "eggs", "whole"] { #expect(value("Egg", 70, "piece").applied(to: item("Eggs", 2, unit))?.nutrition.kcal == 140, "\(unit)") }
        #expect(value("Egg", 70, "piece").applied(to: item("Egg", 2, "large")) == nil)
        #expect(value("Apple pie", 300, "slice").applied(to: item("Apple pie", 1, "pie")) == nil)
    }

    /// 220 kcal with 44 g of carbs must not become 160 kcal with 44 g of carbs.
    @Test func proteinCarbsAndFatFollowTheCalories() throws {
        let bread = try #require(value("Bread", 80, "slice").applied(to: item("Bread", 2, "slice")))
        #expect(bread.nutrition.carbs == 32 && abs((bread.nutrition.protein ?? 0) - 5.818) < 0.001)
        let zero = try #require(value("Cola", 0, "can").applied(to: item("Cola", 1, "can")))
        #expect(zero.nutrition == NutritionValues(kcal: 0, carbs: 0, protein: 0, fat: 0))
        // Without an estimate to scale, unknown is honest.
        #expect(try #require(value("Bread", 80, "slice").applied(to: item("Bread", 1, "slice", nil))).nutrition == NutritionValues(kcal: 80))
    }

    @Test(arguments: [("this bread was 120", 1.0, 120.0), ("2 slices of bread, 120 each", 2, 240), ("2 slices of bread for 300", 2, 300), ("bread for 50 rubles", 1, 110)])
    func whatTheMessageSaysWins(_ message: String, _ quantity: Double, _ kcal: Double) {
        #expect(RememberedFood.apply([value("Bread", 80, "slice")], to: [item("Bread", quantity, "slice", kcal)], message: message)[0].nutrition.kcal == kcal)
    }

    /// The small on-device model can miss the number, so the app reads it.
    @Test(arguments: ["I had a slice of bread, this bread was 120", "bread, 120 kcal", "לחם 120 קלוריות", "один хлеб, 120 ккал", "pan, 120 calorías"])
    func caloriesTheModelMissedAreTheOnesStated(_ message: String) {
        let bread = RememberedFood.apply([value("Bread", 80, "slice")], to: [item("Bread", 1, "slice", 100)], message: message)[0]
        #expect(bread.nutrition.kcal == 120 && bread.nutrition.carbs == 44 * 1.2 && bread.remembered == nil)
    }

    @Test(arguments: [("I drank 200 ml of milk at 1 pm", 122.0), ("200 ml of milk at 13:30", 122), ("200 ml milk, 1% fat", 84), ("200 мл молока в 8", 120)])
    func timesAndPercentagesAreNotCalories(_ message: String, _ estimate: Double) {
        #expect(RememberedFood.apply([value("Milk", 60, per: 100, "ml")], to: [item("Milk", 200, "ml", estimate)], message: message)[0].nutrition.kcal == 120)
    }

    @Test(arguments: ["two slices of bread", "2 slices of bread and a 90 kcal yogurt", "2 slices of bread, 1 yogurt", ""])
    func otherNumbersInTheMessageDoNot(_ message: String) {
        let items = RememberedFood.apply([value("Bread", 80, "slice")], to: [item("Bread", 2, "slice"), item("Yogurt", 1, "cup", 90)], message: message)
        #expect(items.map(\.nutrition.kcal) == [160, 90] && items[1].remembered == nil)
    }

    @Test func aNumberThatIsTheAmountIsNotCalories() {
        #expect(RememberedFood.apply([value("Rice", 130, per: 100, "g")], to: [item("Rice", 200, "g", 200)], message: "200 g of rice")[0].nutrition.kcal == 260)
    }

    @Test func aLabelInThePhotoWinsAndACopiedMealTakesTheValue() {
        var label = item("Bread", 1, "slice", 100); label.provenance = .confirmedLabel
        var corrected = item("Bread", 1, "slice", 120); corrected.nutrientSources["kcal"] = .user
        #expect(RememberedFood.apply([value("Bread", 80, "slice")], to: [label], message: "lunch").map(\.nutrition.kcal) == [100])
        #expect(RememberedFood.apply([value("Bread", 80, "slice")], to: [label, corrected]).map(\.nutrition.kcal) == [80, 80])
    }

    @Test func aCopyOfAForgottenValueKeepsItsCaloriesWithoutTheName() throws {
        let bread = try #require(value("Bread", 80, "slice").applied(to: item("Bread", 2, "slice")))
        let copy = RememberedFood.apply([], to: [bread])[0]
        #expect(copy.nutrition.kcal == 160 && copy.remembered == nil)
    }

    @Test func aCalorieCorrectionOrAnotherNameEndsTheValueAndANewAmountKeepsIt() throws {
        let bread = try #require(value("Bread", 80, "slice").applied(to: item("Bread", 2, "slice")))
        var more = bread; more.quantity = 3
        let three = try diaryCorrectedItem(more, previous: bread, explicitNutrients: [])
        #expect(three.nutrition.kcal == 240 && three.remembered == true)
        var calories = bread; calories.nutrition.kcal = 200
        #expect(try diaryCorrectedItem(calories, previous: bread, explicitNutrients: ["kcal"]).remembered == nil)
        var renamed = bread; renamed.name = "Rye bread"
        #expect(try diaryCorrectedItem(renamed, previous: bread, explicitNutrients: []).remembered == nil)
    }

    @Test func aNewValueReplacesTheOldOneForThatMeasureOnly() {
        var profile = DiaryProfile(name: "Synthetic")
        profile.remember(value("Bread", 80, "slice")); profile.remember(value("Bread", 265, per: 100, "g"))
        profile.remember(value("Slices of bread", 90, "slices")); profile.remember(value("Rye bread", 100, "slice"))
        #expect(profile.rememberedFoods?.map(\.kcal) == [265, 90, 100])
        profile.forget { $0.names("breads") }
        #expect(profile.rememberedFoods?.map(\.name) == ["Rye bread"])
        profile.forget { $0.names("Rye bread") }
        #expect(profile.rememberedFoods == nil)
    }

    @Test func onlyFoodsTheMessageNamesAreSent() {
        let foods = [value("Bread", 80, "slice"), value("Rye bread", 100, "slice"), value("Oat milk", 45, per: 100, "ml")]
        #expect(RememberedFood.mentioned(in: "two slices of bread and milk", foods).map(\.name) == ["Bread"])
        #expect(RememberedFood.mentioned(in: "How was my week?", foods).isEmpty)
    }
}
