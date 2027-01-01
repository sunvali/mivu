import Foundation
import Testing
@testable import Mivu

struct NutritionTableTests {
    let table = NutritionTable.bundled

    @Test func searchPutsPlainFoodsBeforeDishesThatMentionThem() throws {
        #expect(try table.search("apple").first?.description == "Apple, raw")
        #expect(try table.search("diet cola").map(\.description).contains("Soft drink, cola, diet"))
        #expect(try table.search("big mac").first?.description == "Big Mac (McDonalds)")
        #expect(try table.search("pepperoni pizza").allSatisfy { $0.description.lowercased().contains("pepperoni") })
        #expect(try table.search("").isEmpty && table.search("\"*)").isEmpty, "Punctuation never reaches the FTS query")
    }

    @Test func portionsResolveUnitsAndSynonymsButNoDefaultServing() throws {
        let apple = try #require(try table.search("apple").first)
        #expect(try table.portionGrams(code: apple.code, unit: "medium") == 200)
        let rice = try #require(try table.search("rice").first)
        #expect(try table.portionGrams(code: rice.code, unit: "piece") == nil, "No default serving: the caller keeps the model estimate")
        let cola = try #require(try table.search("diet cola").first { $0.description == "Soft drink, cola, diet" })
        #expect(try table.portionGrams(code: cola.code, unit: "can") == 360)
        let pizza = try #require(try table.search("pepperoni pizza", limit: 30).first { $0.description == "Pizza with pepperoni, stuffed crust" })
        #expect(try table.portionGrams(code: pizza.code, unit: "slice") == 164, "A slice resolves to the general 1 piece, NFS portion")
        #expect(apple.per100Grams.kcal == 61)
    }

    @Test(arguments: ["toast", "white toast", "bread", "white bread", "rye bread", "whole wheat bread"])
    func aSliceOfOrdinaryBreadIsANormalSlice(_ phrase: String) throws {
        let bread = try #require(try table.search(phrase).first), kcal = try #require(bread.per100Grams.kcal)
        let grams = try #require(try table.portionGrams(code: bread.code, unit: "slice"))
        #expect((70...100).contains(kcal * grams / 100), "\(bread.description), \(grams) g")
    }

    @Test func aPlainFoodBeatsALongerNameWithItsWord() throws {
        for (phrase, heading) in [("rice", "Rice,"), ("milk", "Milk,"), ("steak", "Steak,"), ("cola", "Soft drink, cola"), ("apple pie", "Pie, apple"), ("toast", "Bread,")] {
            #expect(try table.search(phrase).first?.description.hasPrefix(heading) == true, "\(phrase)")
        }
        #expect(try table.search("scrambled eggs").first?.description.hasPrefix("Egg omelet or scrambled egg") == true)
        // The entry for exactly this food is the only candidate.
        #expect(try table.search("french toast").map(\.description) == ["French toast, NFS"])
        #expect(try table.search("milk").map(\.description) == ["Milk, NFS"])
    }

    @Test func aPortionIsOneOrdinaryUnit() throws {
        func grams(_ description: String, _ unit: String) throws -> Double? {
            try table.portionGrams(code: try #require(try table.search(description, limit: 50).first { $0.description == description }).code, unit: unit)
        }
        #expect(try grams("Bread, white", "slice") == 28, "Not the 10 g snack size")
        #expect(try grams("Bread, white", "large slice") == 43)
        #expect(try grams("Croissant", "croissant") == 57, "Not a miniature one")
        #expect(try grams("Bread, pita", "pita") == 57)
        #expect(try grams("Bacon, NS as to type of meat, cooked", "slice") == 8, "Not a cup of pieces")
        #expect(try grams("Shrimp toast", "slice") == nil, "Half a slice is not one")
        #expect(try grams("Cheese, NFS", "slice") == 21)
        #expect(try grams("Beer", "bottle") == 360, "Not the 40 fl oz one")
        #expect(try grams("Carrots, raw", "piece") == nil, "A whole carrot is not one slice of it")
    }

    // The table has no "piece" of a food people count, so "two bananas" kept an estimate for one.
    @Test func onePieceOfACountedFoodIsTheWholeOne() throws {
        func whole(_ description: String, _ name: String) throws -> Double? {
            try table.wholeGrams(try #require(try table.search(description, limit: 50).first { $0.description == description }), named: name)
        }
        for (food, name, grams) in [("Banana, raw", "bananas", 126.0), ("Egg, whole, raw", "egg", 50), ("Apple, raw", "apple", 200), ("Orange, raw", "orange", 154),
                                    ("Carrots, raw", "carrot", 60), ("Cookie, NFS", "cookies", 30), ("Croissant", "croissant", 57)] {
            #expect(try whole(food, name) == grams, "\(food)")
        }
        #expect(try whole("Pie, apple", "apple pie") ?? 0 < 300, "Not the whole pie")
        #expect(try whole("Fish, cod, fried", "fried fish") == nil, "Not the whole fish")
        #expect(try whole("Taco or tostada salad, meatless", "tostada") == nil, "Another food")
    }
}
