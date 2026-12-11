import Foundation
import Testing
@testable import Mivu

/// Synthetic weeks around Thursday 2026-12-10: the letter is about Monday 2026-11-30 to Sunday 2026-12-06.
/// Indexes count days from that Monday, so 0...6 is the week and -7...-1 the week before.
struct WeeklyLetterTests {
    private let week = ["2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"]
    private func label(_ index: Int) -> String { DiaryWeek.adding(index, to: "2026-11-30")! }

    private func day(_ index: Int, kcal: Double? = 2000, target: Double? = 2000, protein: Double? = nil, proteinTarget: Double? = nil,
                     status: DayStatus? = .closed) -> DailyProgress {
        let goal = GoalRecord(effectiveLocalDate: "2026-01-01", timeZoneID: "UTC",
                              targets: NutritionValues(kcal: target, protein: proteinTarget), goalWeightKg: nil, exerciseCreditEnabled: false)
        return DailyProgress(localDate: label(index), status: status,
                             foodTotals: status == nil ? nil : NutritionTotals(kcal: kcal, carbs: nil, protein: protein, fat: nil, unknownItemCount: 0),
                             goal: goal, remainingFromRecorded: NutritionValues(), workoutCount: 0, estimatedBurnKcal: nil, exerciseAdjustedKcalRemaining: nil)
    }
    /// The week and the week before, on target unless `change` says otherwise.
    private func reports(_ change: (Int) -> DailyProgress? = { _ in nil }) -> [DailyProgress] { (-7...6).map { change($0) ?? day($0) } }
    /// Newest first, as the diary returns them.
    private func meals(_ meals: [(Int, [String])]) -> [RecentMeal] {
        meals.sorted { $0.0 > $1.0 }.map { index, names in
            let eaten = DiaryWeek.date(label(index))!
            return RecentMeal(localDate: label(index), meal: MealReadModel(
                id: UUID(), dayID: UUID(), capturedAt: eaten, eatenAt: eaten, revision: 1, timePrecision: .exact, timeZoneID: nil,
                items: names.map { FoodItem(name: $0, nutrition: NutritionValues()) }, submissions: [], photos: [], sourceTurnID: nil))
        }
    }
    private var yogurt: [RecentMeal] { meals([(0, ["Synthetic yogurt"]), (2, ["Synthetic yogurt"])]) }
    private func letter(_ reports: [DailyProgress]? = nil, weight: Double? = nil, meals: [RecentMeal]? = nil) -> WeeklyLetter? {
        WeeklyLetter.compose(week: week, reports: reports ?? self.reports(), weightChangeKg: weight, meals: meals ?? yogurt)
    }

    @Test func theWeekIsTheLastFullMondayToSunday() {
        #expect(WeeklyLetter.week(before: "2026-12-10") == week)
        #expect(WeeklyLetter.week(before: "2026-12-07") == week, "Monday morning is about the week that just ended")
        #expect(WeeklyLetter.week(before: "2026-12-13") == week, "and so is the Sunday after")
        #expect(WeeklyLetter.week(before: "2026-12-14").first == "2026-12-07")
    }

    @Test func noLetterUnderFourLoggedDays() {
        #expect(letter(reports { $0 >= 4 ? day($0, status: nil) : nil })?.lines.first == .loggedNear(days: 4, near: 4))
        #expect(letter(reports { $0 >= 3 ? day($0, status: nil) : nil }) == nil)
        // A tracked day with no known energy is not a logged day on Progress either.
        #expect(letter(reports { $0 >= 3 ? day($0, kcal: nil) : nil }) == nil)
    }

    @Test func noLetterWithOnlyOneFact() {
        #expect(letter(meals: []) == nil)
        #expect(letter()?.lines == [.loggedNear(days: 7, near: 7), .favourite(name: "Synthetic yogurt", meals: 2), .idea(.keepGoing)])
    }

    @Test func nearDaysAreNamedWhenTheyAreMostOfTheWeek() {
        // 15% over is "a bit off", not near.
        #expect(letter(reports { $0 >= 0 && $0 < 3 ? day($0, kcal: 2300) : nil })?.lines.first == .loggedNear(days: 7, near: 4))
        #expect(letter(reports { $0 >= 0 && $0 < 4 ? day($0, kcal: 2300) : nil })?.lines.first == .logged(days: 7))
        // Exactly half of six judged days is not most of them.
        #expect(letter(reports { $0 == 6 ? day($0, status: nil) : $0 >= 0 && $0 < 3 ? day($0, kcal: 2300) : nil })?.lines.first == .logged(days: 6))
        #expect(letter(reports { $0 >= 0 ? day($0, target: nil) : nil })?.lines.first == .logged(days: 7), "No target, nothing to be near")
    }

    @Test func favouriteFoodCountsMealsNotItems() {
        func favourite(_ list: [(Int, [String])]) -> WeeklyLetter.Line? {
            letter(weight: 0, meals: meals(list))?.lines.first { if case .favourite = $0 { true } else { false } }
        }
        #expect(favourite([(0, ["Synthetic latte"]), (1, ["Synthetic banana"])]) == nil, "Once is not a favourite")
        #expect(favourite([(0, ["Synthetic latte", "Synthetic latte", "Synthetic latte"]), (1, ["Synthetic banana"])]) == nil, "Three in one meal is one meal")
        #expect(favourite([(0, ["synthetic LATTE "]), (3, ["Synthetic latte"]), (4, ["Synthetic banana"])]) == .favourite(name: "Synthetic latte", meals: 2),
                "Case and outer spaces do not split a food; the newest spelling names it")
        #expect(favourite([(0, ["Synthetic latte"]), (1, ["Synthetic latte"]), (2, ["Synthetic banana"]), (5, ["Synthetic banana"])])
                == .favourite(name: "Synthetic banana", meals: 2), "A tie goes to the food eaten most recently")
        #expect(favourite([(-1, ["Synthetic latte"]), (0, ["Synthetic latte"])]) == nil, "Meals outside the week do not count")
    }

    @Test func proteinIsComparedWithTheWeekBefore() {
        func lines(_ now: Double?, _ before: Double?, knownNow: Int = 7, knownBefore: Int = 7) -> [WeeklyLetter.Line] {
            letter(reports { index in
                let known = index >= 0 ? index < knownNow : index + 7 < knownBefore
                return day(index, protein: known ? (index >= 0 ? now : before) : nil)
            })?.lines ?? []
        }
        #expect(lines(110, 100).contains(.proteinUp))
        #expect(!lines(109, 100).contains(.proteinUp))
        #expect(lines(109, 100).contains(.proteinSteady))
        #expect(lines(90, 100).contains(.proteinSteady))
        #expect(lines(89, 100).filter { $0 == .proteinUp || $0 == .proteinSteady } == [], "A lower week says nothing")
        #expect(lines(110, 100, knownNow: 2).filter { $0 == .proteinUp || $0 == .proteinSteady } == [], "Two days are too few")
        #expect(lines(110, 100, knownBefore: 2).filter { $0 == .proteinUp || $0 == .proteinSteady } == [])
        #expect(lines(110, 100, knownNow: 3, knownBefore: 3).contains(.proteinUp))
        #expect(lines(110, nil).filter { $0 == .proteinUp || $0 == .proteinSteady } == [], "A first week has nothing to compare with")
    }

    /// The change is the report's own (`ProgressAnalytics.weight`), which needs three weigh-in days in each week.
    @Test func weightIsTheWeeksAverageAgainstTheWeekBefore() {
        func weight(_ change: Double?) -> WeeklyLetter.Line? { letter(weight: change)?.lines.first { if case .weight = $0 { true } else { $0 == .weightSteady } } }
        #expect(weight(nil) == nil)
        #expect(weight(-0.4) == .weight(kg: -0.4))
        #expect(weight(0.1) == .weight(kg: 0.1))
        #expect(weight(0.09) == .weightSteady)
        #expect(weight(-0.09) == .weightSteady)
    }

    @Test func oneKindIdeaClosesTheLetter() {
        func idea(_ change: @escaping (Int) -> DailyProgress?) -> WeeklyLetter.Line? { letter(reports { $0 >= 0 ? change($0) : nil })?.lines.last }
        #expect(idea { _ in nil } == .idea(.keepGoing))
        // Under 80% of the protein target on 3 of 5 known days is 60%.
        #expect(idea { $0 < 5 ? self.day($0, protein: $0 < 3 ? 79 : 100, proteinTarget: 100) : nil } == .idea(.protein))
        #expect(idea { $0 < 5 ? self.day($0, protein: $0 < 2 ? 79 : 100, proteinTarget: 100) : nil } == .idea(.keepGoing))
        #expect(idea { $0 < 2 ? self.day($0, protein: 50, proteinTarget: 100) : nil } == .idea(.keepGoing), "Two known days are too few")
        // More than 20% from the target, as Pip's daily notices judge a day.
        #expect(idea { $0 < 3 ? self.day($0, kcal: 2401) : nil } == .idea(.lighter))
        #expect(idea { $0 < 3 ? self.day($0, kcal: 2400) : nil } == .idea(.keepGoing))
        #expect(idea { $0 < 2 ? self.day($0, kcal: 2500) : nil } == .idea(.keepGoing))
        #expect(idea { $0 < 3 ? self.day($0, kcal: 1500) : nil } == .idea(.fuller))
    }

    @Test func fiveLinesAtMostAndThePictureKeepsNumbersHome() throws {
        let full = try #require(letter(reports { day($0, protein: $0 >= 0 ? 120 : 100) }, weight: -0.3))
        #expect(full.start == "2026-11-30")
        #expect(full.end == "2026-12-06")
        #expect(full.lines.count == 5)
        #expect(full.lines.last == .idea(.keepGoing))
        #expect(full.sharedLines == [.loggedNear(days: 7, near: 7), .favourite(name: "Synthetic yogurt", meals: 2), .idea(.keepGoing)])
        // A tip says what the week lacked, so the picture closes with Pip's goodbye instead.
        let tipped = WeeklyLetter(start: full.start, end: full.end, lines: [.logged(days: 5), .proteinSteady, .idea(.protein)])
        #expect(tipped.sharedLines == [.logged(days: 5), .idea(.keepGoing)])
    }

    @Test func wordsCarryNoGuiltOrStreaks() {
        let lines: [WeeklyLetter.Line] = [.logged(days: 4), .loggedNear(days: 6, near: 5), .favourite(name: "Synthetic yogurt", meals: 3), .proteinUp, .proteinSteady,
                                          .weight(kg: -0.4), .weight(kg: 0.4), .weightSteady, .idea(.protein), .idea(.lighter), .idea(.fuller), .idea(.keepGoing)]
        for line in lines {
            let text = line.text(unit: "kg").lowercased()
            #expect(!text.isEmpty)
            for word in ["streak", "in a row", "running", "only", "missed", "fail", "bad", "cheat", "should", "kcal", "calories over"] {
                #expect(!text.contains(word), "\(text) says \(word)")
            }
        }
        #expect(WeeklyLetter.Line.weight(kg: -0.45359237).text(unit: "lb").contains("1.0"))
        let long = WeeklyLetter.Line.favourite(name: String(repeating: "a", count: 60), meals: 2).text(unit: "kg")
        #expect(long.contains(String(repeating: "a", count: 40) + "…") && !long.contains(String(repeating: "a", count: 41)))
    }

    @Test func marksArePerProfileAndPerWeek() throws {
        let defaults = try #require(UserDefaults(suiteName: UUID().uuidString)), store = WeeklyLetterStore(defaults: defaults), profile = UUID()
        #expect(store.mark(for: profile, week: "2026-12-06") == WeeklyLetterMark(week: "2026-12-06"))
        store.save(WeeklyLetterMark(week: "2026-12-06", opened: true, morningDay: "2026-12-07"), for: profile)
        #expect(store.mark(for: profile, week: "2026-12-06").opened)
        #expect(store.mark(for: UUID(), week: "2026-12-06") == WeeklyLetterMark(week: "2026-12-06"))
        #expect(store.mark(for: profile, week: "2026-12-13") == WeeklyLetterMark(week: "2026-12-13"), "Next week's letter starts unread")
    }
}
