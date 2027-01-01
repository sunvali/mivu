import Foundation
import Testing
@testable import Mivu

struct QuickPromptsTests {
    private var calendar: Calendar { var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!; return c }
    private func at(_ day: Int, _ hour: Int, _ minute: Int = 0) -> Date {
        calendar.date(from: DateComponents(year: 2026, month: 11, day: day, hour: hour, minute: minute))!
    }
    private func meal(day: Int = 17, hour: Int, minute: Int = 0, items: [(String, Double, String)] = [("oats", 1, "bowl")],
                      kcal: Double? = 320, revision: Int = 1, id: UUID = UUID()) -> MealReadModel {
        let foods = items.enumerated().map { index, item in
            FoodItem(name: item.0, quantity: item.1, unit: item.2, nutrition: NutritionValues(kcal: index == 0 ? kcal : 0))
        }
        return MealReadModel(id: id, dayID: UUID(), capturedAt: at(day, hour, minute), eatenAt: at(day, hour, minute), revision: revision,
                             timePrecision: nil, items: foods, submissions: [], photos: [], sourceTurnID: nil)
    }
    private func committed(_ meal: MealReadModel) -> [CoachCommittedItem] {
        meal.items.map { CoachCommittedItem(itemID: $0.id, name: $0.name, quantity: $0.quantity, unit: $0.unit) }
    }
    private func recent(_ day: Int, _ meal: MealReadModel) -> RecentMeal { RecentMeal(localDate: "2026-11-\(day)", meal: meal) }
    private func input(hour: Int = 12, todaysMeals: [MealReadModel] = [], recent: [RecentMeal] = [], usual: UsualMeal? = nil, kcalTarget: Double? = 1600,
                       proteinEaten: Double? = nil, proteinTarget: Double? = nil, weighedToday: Bool = false,
                       morningCardShowing: Bool = false, latest: QuickPromptLatest? = nil, limit: Int = 4, wide: Bool = false,
                       hidden: Set<String> = [], notice: PipNotice? = nil, canSuggest: Bool = true,
                       kitchenPromptsShowing: Bool = false) -> QuickPromptInput {
        QuickPromptInput(hour: hour, today: "2026-11-17", yesterday: "2026-11-16", calendar: calendar, todaysMeals: todaysMeals,
                         recent: recent, usual: usual, kcalEaten: nil, kcalTarget: kcalTarget, proteinEaten: proteinEaten, proteinTarget: proteinTarget,
                         weighedToday: weighedToday, morningCardShowing: morningCardShowing, latest: latest, limit: limit, wide: wide, hidden: hidden,
                         notice: notice, canSuggest: canSuggest, kitchenPromptsShowing: kitchenPromptsShowing)
    }

    @Test func kitchenOffersIngredientAndPortionForTheMeal() {
        let chips = QuickPrompts.kitchen(for: meal(hour: 13), calendar: calendar)
        #expect(chips.map(\.id) == ["kitchen.ingredient", "kitchen.portion"])
        #expect(chips.map(\.action) == [.fill("Add an ingredient to lunch: "), .fill("Change the lunch portion: ")])
    }

    @Test func kitchenOffersNothingWithoutAMeal() {
        #expect(QuickPrompts.kitchen(for: nil, calendar: calendar).isEmpty)
    }

    @Test func kitchenPromptsSuppressDuplicatePortionFollowUpWhileKeepingOthers() {
        let lunch = meal(hour: 13, minute: 10)
        let followUps = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch],
            latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17"), kitchenPromptsShowing: true))
        #expect(followUps.map(\.id) == ["ask.calories", "add.drink"])
        let noGoal = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], kcalTarget: nil,
            latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17"), kitchenPromptsShowing: true))
        #expect(noGoal.map(\.id) == ["ask.balanced", "add.drink"])
        let slot = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], kitchenPromptsShowing: true))
        #expect(slot.map(\.id) == ["ask.calories", "log.snack", "log.weight", "ask.better"])
    }

    @Test func offerChipLeadsTheRow() throws {
        let chips = QuickPrompts.choose(input(hour: 9, notice: .proteinShort(short: 9, days: 12)))
        let first = try #require(chips.first)
        #expect(first.id == "pip.notice")
        #expect(first.title == "Easy ways to add protein")
        #expect(first.action == .send("My protein has been short of my target lately. Give me easy ways to add some."))
        #expect(chips.count == 4)
        #expect(chips.filter { $0.id == "pip.notice" }.count == 1)
    }

    @Test func offerChipIgnoresHiddenAndCountsTowardLimit() {
        let chips = QuickPrompts.choose(input(hour: 9, limit: 2, hidden: ["pip.notice"], notice: .lateDinners(count: 3)))
        #expect(chips.map(\.id).first == "pip.notice")
        #expect(chips.count == 2)
    }

    @Test func noOfferChipForWinsOrAfterAMeal() {
        #expect(!QuickPrompts.choose(input(hour: 9, notice: .bestWeek(near: 6, days: 7))).contains { $0.id == "pip.notice" })
        #expect(!QuickPrompts.choose(input(hour: 9, notice: nil)).contains { $0.id == "pip.notice" })
        let eaten = QuickPrompts.choose(input(hour: 9, todaysMeals: [meal(hour: 8)], notice: .lateDinners(count: 3)))
        #expect(!eaten.contains { $0.id == "pip.notice" })
    }

    @Test func morningWithYesterdaysBreakfastLeadsWithSameBreakfast() {
        let source = meal(day: 16, hour: 8, minute: 20)
        let chips = QuickPrompts.choose(input(hour: 8, recent: [recent(16, source)]))
        #expect(chips.map(\.id) == ["relog", "ask.yesterday", "log.slot", "log.weight"])
        #expect(chips.first?.title == "Same breakfast")
        #expect(chips.first?.kcal == 320)
        #expect(chips.first?.action == .relog(mealID: source.id, text: "For breakfast I had oats 1 bowl", excerpt: "Same breakfast · 320 kcal"))
    }

    @Test func aUsualMealLogsAtOnceAndReplacesYesterdays() {
        let usual = UsualMeal(meal: meal(day: 14, hour: 8, kcal: 410), kcal: 410, minute: 480)
        let chips = QuickPrompts.choose(input(hour: 8, recent: [recent(16, meal(day: 16, hour: 8))], usual: usual))
        #expect(chips.first == QuickPrompt(id: "relog", title: "Usual breakfast", symbol: nil, kcal: 410, meal: usual.meal, action: .log(usual)))
        #expect(chips.filter { $0.id == "relog" }.count == 1)
        // The on-device model can use it too: no model is involved.
        #expect(QuickPrompts.choose(input(hour: 8, usual: usual, canSuggest: false)).first?.action == .log(usual))
    }

    @Test func twoEqualMealsBeforeYesterdayAreNotYetUsual() {
        let chips = QuickPrompts.choose(input(hour: 20, recent: [recent(12, meal(day: 12, hour: 19)), recent(10, meal(day: 10, hour: 19))]))
        #expect(!chips.map(\.id).contains("relog"))
    }

    @Test func afterAMealLogTheFollowUpsLeadWithTheQuestion() {
        let lunch = meal(hour: 13, minute: 10)
        let chips = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17")))
        #expect(chips.map(\.id) == ["ask.calories", "fix.portion", "add.drink"])
        #expect(chips[1].action == .fill("Make lunch a smaller portion: "))
        #expect(chips[2].action == .fill("Add a drink to lunch: "))
    }

    @Test func followUpsNeedTodaysExchange() {
        let lunch = meal(hour: 13)
        let chips = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-16")))
        #expect(!chips.map(\.id).contains("fix.portion"))
        #expect(chips.map(\.id).contains("log.snack"))
    }

    @Test func changedMealDropsItsFollowUps() {
        var lunch = meal(hour: 13)
        let receipt = committed(lunch)
        lunch.items[0].quantity = 2
        let chips = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], latest: .meal(id: lunch.id, items: receipt, localDate: "2026-11-17")))
        #expect(!chips.map(\.id).contains("fix.portion"))
    }

    @Test func eveningShortOnProteinAsksForIdeas() {
        let ids = QuickPrompts.choose(input(hour: 20, proteinEaten: 40, proteinTarget: 100)).map(\.id)
        #expect(ids.contains("ask.protein"))
        #expect(!ids.contains("ask.calories"))
    }

    @Test func wideSwapsCaloriesForBalancedAndLimitKeepsASend() {
        let ids = QuickPrompts.choose(input(hour: 13, todaysMeals: [meal(hour: 9)], wide: true)).map(\.id)
        #expect(ids.contains("ask.balanced"))
        #expect(!ids.contains("ask.calories"))
        // With nothing eaten yet there is no day to judge.
        let empty = QuickPrompts.choose(input(hour: 13, wide: true)).map(\.id)
        #expect(!empty.contains("ask.balanced") && !empty.contains("ask.calories"))
        let source = meal(day: 16, hour: 8)
        let two = QuickPrompts.choose(input(hour: 8, recent: [recent(16, source)], limit: 2))
        #expect(two.count == 2)
        #expect(two.contains { $0.sends })
    }

    @Test func hiddenChipsAreSkippedBeforeTheLimit() {
        let source = meal(day: 16, hour: 8)
        let ids = QuickPrompts.choose(input(hour: 8, recent: [recent(16, source)], hidden: ["relog"])).map(\.id)
        #expect(ids == ["ask.yesterday", "log.slot", "log.weight", "ask.order"])
    }

    @Test func sendChipStaysInTheFirstTwo() {
        let source = meal(day: 16, hour: 13)
        let ids = QuickPrompts.choose(input(hour: 13, recent: [recent(16, source)], hidden: ["ask.calories"])).map(\.id)
        #expect(ids == ["relog", "log.slot", "log.weight", "ask.order"])
        let shown = QuickPrompts.choose(input(hour: 13, recent: [recent(16, source)])).map(\.id)
        #expect(shown == ["relog", "ask.calories", "log.slot", "log.weight"])
    }

    @Test func newUserWithoutTargetGetsNoSentQuestions() {
        let chips = QuickPrompts.choose(input(hour: 13, kcalTarget: nil))
        #expect(chips.map(\.id) == ["log.slot", "log.weight", "ask.order", "ask.eat"])
        #expect(!chips.contains { $0.sends })
    }

    @Test func withoutACalorieGoalAMealAsksAboutBalance() {
        let lunch = meal(hour: 13, minute: 10)
        let ids = QuickPrompts.choose(input(hour: 13, todaysMeals: [lunch], kcalTarget: nil,
                                            latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17"))).map(\.id)
        #expect(ids == ["ask.balanced", "fix.portion", "add.drink"])
        #expect(QuickPrompts.choose(input(hour: 13, kcalTarget: nil, latest: .workout(localDate: "2026-11-17"))).map(\.id) == ["log.slot", "log.weight", "ask.order", "ask.eat"])
    }

    @Test func loggedSlotOffersASnack() {
        let ids = QuickPrompts.choose(input(hour: 13, todaysMeals: [meal(hour: 12)])).map(\.id)
        #expect(ids == ["ask.calories", "log.snack", "log.weight", "ask.better"])
    }

    /// Logging chips keep their places; an advice chip only takes room they leave free, and only fills the box.
    @Test func adviceChipOnlyTakesLeftoverRoom() {
        let chips = QuickPrompts.choose(input(hour: 13))
        #expect(chips.map(\.id) == ["ask.calories", "log.slot", "log.weight", "ask.order"])
        #expect(chips.last?.action == .camera("What should I order?"))
        let weighed = QuickPrompts.choose(input(hour: 13, weighedToday: true))
        #expect(weighed.map(\.id) == ["ask.calories", "log.slot", "ask.order", "ask.eat"])
        #expect(weighed.last?.action == .fill("What should I eat next? "))
        #expect(QuickPrompts.choose(input(hour: 13, limit: 2)).map(\.id) == ["ask.calories", "log.slot"])
        let full = QuickPrompts.choose(input(hour: 8, recent: [recent(16, meal(day: 16, hour: 8))])).map(\.id)
        #expect(full == ["relog", "ask.yesterday", "log.slot", "log.weight"])
        let logged = QuickPrompts.choose(input(hour: 13, todaysMeals: [meal(hour: 12)]))
        #expect(logged.last?.action == .fill("Which is better: "))
        #expect(!QuickPrompts.choose(input(hour: 13, hidden: ["ask.eat"])).map(\.id).contains("ask.eat"))
    }

    /// The camera chip is for before a meal, and only where Coach can answer with options.
    @Test func orderChipNeedsAnUnloggedSlotAndACoachThatSuggests() {
        #expect(!QuickPrompts.choose(input(hour: 13, todaysMeals: [meal(hour: 12)], limit: 9)).map(\.id).contains("ask.order"))
        #expect(!QuickPrompts.choose(input(hour: 13, hidden: ["ask.order"])).map(\.id).contains("ask.order"))
    }

    /// The on-device model only logs food and says what is left, so nothing else is offered.
    @Test func onDeviceCoachOffersOnlyWhatItCanDo() {
        #expect(QuickPrompts.choose(input(hour: 13, limit: 9, canSuggest: false)).map(\.id) == ["ask.calories", "log.slot"])
        #expect(QuickPrompts.choose(input(hour: 9, limit: 9, notice: .proteinShort(short: 9, days: 12), canSuggest: false)).map(\.id) == ["ask.calories", "log.slot"])
        let dinner = meal(hour: 19)
        #expect(QuickPrompts.choose(input(hour: 19, todaysMeals: [dinner], proteinEaten: 5, proteinTarget: 100, latest: .meal(id: dinner.id, items: committed(dinner), localDate: "2026-11-17"), limit: 9, canSuggest: false)).map(\.id) == ["ask.calories", "add.drink"])
    }

    @Test func weighInAndMorningCardHideTheWeightChip() {
        #expect(!QuickPrompts.choose(input(hour: 8, weighedToday: true)).map(\.id).contains("log.weight"))
        #expect(!QuickPrompts.choose(input(hour: 8, morningCardShowing: true)).map(\.id).contains("log.weight"))
    }

    @Test func weighInAndWorkoutFollowUps() {
        #expect(QuickPrompts.choose(input(hour: 8, weighedToday: true, latest: .weight(localDate: "2026-11-17"))).map(\.id).first == "ask.trend")
        #expect(QuickPrompts.choose(input(hour: 13, latest: .workout(localDate: "2026-11-17"))).map(\.id).first == "ask.calories")
    }

    @Test func dateOnlyMealsAreNotReloggedForASlot() {
        var source = meal(day: 16, hour: 0)
        source.timePrecision = .dateOnly
        #expect(!QuickPrompts.choose(input(hour: 8, recent: [recent(16, source)])).map(\.id).contains("relog"))
    }

    @Test func mealWithoutKnownCaloriesIsNotOffered() {
        let source = meal(day: 16, hour: 8, kcal: nil)
        #expect(!QuickPrompts.choose(input(hour: 8, recent: [recent(16, source)])).map(\.id).contains("relog"))
    }

    @Test func everyTitleFitsEighteenCharacters() {
        let lunch = meal(hour: 13)
        let cases = [
            input(hour: 8, recent: [recent(16, meal(day: 16, hour: 8))]), input(hour: 13), input(hour: 20, proteinEaten: 1, proteinTarget: 100),
            input(hour: 13, todaysMeals: [lunch], latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17")),
            input(hour: 13, wide: true), input(hour: 8, latest: .weight(localDate: "2026-11-17")), input(hour: 13, todaysMeals: [lunch]),
            input(hour: 20, recent: [recent(10, meal(day: 10, hour: 19)), recent(12, meal(day: 12, hour: 19))])
        ]
        for chip in cases.flatMap({ QuickPrompts.choose($0) }) { #expect(chip.title.count <= 18, "\(chip.title)") }
    }

    @Test func sendChipsAreTheApprovedQuestions() {
        let approved = ["How was yesterday?", "Calories left?", "Was it balanced?", "Protein ideas?", "Weekly trend?"]
        let lunch = meal(hour: 13)
        let cases = [input(hour: 8), input(hour: 13), input(hour: 20, proteinEaten: 1, proteinTarget: 100), input(hour: 13, wide: true),
                     input(hour: 8, latest: .weight(localDate: "2026-11-17")),
                     input(hour: 13, todaysMeals: [lunch], latest: .meal(id: lunch.id, items: committed(lunch), localDate: "2026-11-17"))]
        for chip in cases.flatMap({ QuickPrompts.choose($0) }) {
            if case .send(let text) = chip.action { #expect(approved.contains(text)) }
        }
    }
}
