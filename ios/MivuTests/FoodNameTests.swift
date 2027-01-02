import Testing
@testable import Mivu

struct FoodNameTests {
    @Test(arguments: [
        ["Bread", "breads", "a slice of bread", "Bread (2 slices)"], ["tomato", "Tomatoes"], ["3% milk", "milk 3%", "Milk (3%)"], ["Bread (30 g)", "bread"], ["Skim milk", "skim milk (1 cup)"], ["berry", "berries"], ["sandwich", "sandwiches"],
        ["pan", "panes", "rebanada de pan"], ["limón", "limones"], ["nuez", "nueces"],
        ["לחם", "לחמים", "פרוסת לחם", "פרוסות לחם"], ["ביצה", "ביצים"], ["עוגה", "עוגות"], ["לחמניה", "לחמניות", "לחמנייה"],
        ["хлеб", "хлеба", "ломтик хлеба", "2 ломтика хлеба"], ["яйцо", "яйца", "яиц"], ["яблоко", "яблоки", "яблок"], ["огурец", "огурцы", "огурцов"],
    ])
    func formsOfOneFoodAreTheSameWords(_ names: [String]) {
        let first = FoodName.words(names[0])
        for name in names.dropFirst() { #expect(FoodName.words(name) == first, "\(name): \(FoodName.words(name)) is not \(first)") }
    }

    @Test(arguments: [
        ("bread", "banana bread"), ("bread", "rye bread"), ("milk", "oat milk"), ("milk 3%", "milk 1%"), ("3% milk", "1% milk"), ("3% milk", "milk"), ("חלב 3%", "חלב 1%"), ("5% cottage cheese", "9% cottage cheese"),
        ("milk (skim)", "milk"), ("bread (gluten free)", "bread"), ("cup noodles", "noodles"), ("chocolate milk", "milk chocolate"),
        ("pan", "pan integral"), ("לחם", "לחם שיפון"), ("לחם", "לחמניה"), ("хлеб", "ржаной хлеб"), ("сыр", "сырники"), ("yogurt", "yogurt without sugar"),
    ])
    func differentFoodsKeepDifferentWords(_ a: String, _ b: String) { #expect(FoodName.words(a) != FoodName.words(b)) }

    @Test func aNameOfOnlySmallWordsKeepsThem() { #expect(!FoodName.words("Cup").isEmpty) }
}
