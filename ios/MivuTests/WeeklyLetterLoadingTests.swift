import Foundation
import SwiftUI
import Testing
@testable import Mivu

/// A synthetic diary of 21 closed days ending yesterday, Wednesday 2026-12-09: one bowl a day on the calorie target and short on
/// protein, with three weigh-ins in the week the letter is about (Monday 2026-11-30 to Sunday 2026-12-06) and three the week before.
@Suite @MainActor struct WeeklyLetterLoadingTests {
    private let now = ISO8601DateFormatter().date(from: "2026-12-10T12:00:00Z")!
    private let today = "2026-12-10"
    private let lines: [WeeklyLetter.Line] = [.loggedNear(days: 7, near: 7), .favourite(name: "Synthetic bowl", meals: 7), .proteinSteady, .idea(.protein)]

    private func snapshot(name: String = "Synthetic letter", meals withMeals: Bool = true) -> DiarySnapshot {
        var days: [TrackingDay] = [], meals: [DiaryMeal] = [], weights: [WeightEntry] = []
        for offset in (0...21).reversed() {
            let start = now.addingTimeInterval(TimeInterval(-offset * 86_400 - 12 * 3600))
            let day = TrackingDay(localDate: diaryDateLabel(start, zone: "UTC"), timeZoneID: "UTC", startAt: start, completeness: offset == 0 ? .unknown : .complete)
            days.append(day)
            guard offset > 0, withMeals else { continue }
            let eaten = start.addingTimeInterval(9 * 3600)
            meals.append(DiaryMeal(dayID: day.id, capturedAt: eaten, eatenAt: eaten, revision: 1,
                items: [FoodItem(name: "Synthetic bowl", quantity: 1, unit: "bowl", nutrition: NutritionValues(kcal: 2000, carbs: 200, protein: 50, fat: 60),
                                 provenance: .estimate, reference: "Synthetic bowl")],
                submissions: [MealSubmission(baseRevision: 0, text: "Synthetic bowl", photoIDs: [], reviewFirst: false, state: .saved)]))
            // Monday, Thursday and Sunday of the letter's week average 79.5 kg, and of the week before 80.
            if let kg = [17: 80.3, 14: 79.7, 11: 80, 10: 79.9, 7: 79.2, 4: 79.4][offset] { weights.append(WeightEntry(dayID: day.id, measuredAt: eaten, value: kg)) }
        }
        let goal = GoalRecord(effectiveLocalDate: days[0].localDate, timeZoneID: "UTC",
                              targets: NutritionValues(kcal: 2000, carbs: 200, protein: 100, fat: 60), goalWeightKg: nil, exerciseCreditEnabled: false)
        return DiarySnapshot(revision: 1, profile: DiaryProfile(name: name, timeZoneID: "UTC"), days: days, meals: meals, weights: weights, goals: [goal],
                             activeDayID: days.last?.id, previousDayConfirmedAt: now)
    }

    private struct Fixture {
        let diary: DiaryViewModel, store: DiaryStore, defaults: UserDefaults, profileID: UUID, root: URL
        var mark: WeeklyLetterMark { WeeklyLetterStore(defaults: defaults).mark(for: profileID, week: "2026-12-06") }
    }
    private func fixture() async throws -> Fixture {
        let root = URL.temporaryDirectory.appending(path: "PipLetter-" + UUID().uuidString), clock = now
        let store = DiaryStore(directory: root, currentTime: { clock })
        let profileID = try await store.importProfile(snapshot()).head.profile.id
        let defaults = try #require(UserDefaults(suiteName: UUID().uuidString))
        let diary = DiaryViewModel(store: store, preferences: defaults, deviceTimeZone: { TimeZone(identifier: "UTC")! })
        await diary.load(createDefaultProfile: false)
        if diary.readModel?.head.profile.id != profileID { await diary.switchProfile(profileID) }
        #expect(diary.activeDay?.localDate == today)
        return Fixture(diary: diary, store: store, defaults: defaults, profileID: profileID, root: root)
    }

    @Test func loadsLastWeeksLetterUnread() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        #expect(f.diary.weeklyLetter == nil)
        await f.diary.loadWeeklyLetter()
        let letter = try #require(f.diary.weeklyLetter)
        #expect(letter.start == "2026-11-30" && letter.end == "2026-12-06")
        #expect(letter.sharedLines == [lines[0], lines[1], .idea(.keepGoing)])
        #expect(letter.lines[2] == .proteinSteady)
        guard case .weight(let kg) = letter.lines[3] else { Issue.record("no weight line"); return }
        #expect(abs(kg + 0.5) < 0.001, "The noisy weigh-ins average half a kilogram lower")
        #expect(f.diary.weeklyLetterUnread)
        #expect(!f.diary.weeklyLetterInMorning, "Progress loading it does not spend the morning")
        #expect(f.mark == WeeklyLetterMark(week: "2026-12-06"))
    }

    @Test func morningCarriesItOnOneDayOnly() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        await f.diary.loadWeeklyLetter(morning: true)
        #expect(f.diary.weeklyLetterInMorning)
        #expect(f.mark.morningDay == today)
        await f.diary.rollOverDay(at: now.addingTimeInterval(86_400))
        #expect(f.diary.activeDay?.localDate == "2026-12-11")
        #expect(f.diary.weeklyLetter == nil, "A new day never shows what was loaded for the day before")
        await f.diary.loadWeeklyLetter(morning: true)
        #expect(f.diary.weeklyLetterUnread, "Still the same week's letter, waiting on Progress")
        #expect(!f.diary.weeklyLetterInMorning)
        #expect(f.mark.morningDay == today)
    }

    @Test func openingItIsRemembered() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        await f.diary.loadWeeklyLetter(morning: true)
        f.diary.markWeeklyLetterOpened()
        #expect(f.diary.weeklyLetter != nil, "An opened letter can be read again")
        #expect(!f.diary.weeklyLetterUnread)
        #expect(!f.diary.weeklyLetterInMorning)
        #expect(f.mark.opened)
        let again = DiaryViewModel(store: f.store, preferences: f.defaults, deviceTimeZone: { TimeZone(identifier: "UTC")! })
        await again.load(createDefaultProfile: false)
        if again.readModel?.head.profile.id != f.profileID { await again.switchProfile(f.profileID) }
        await again.loadWeeklyLetter(morning: true)
        #expect(again.weeklyLetter != nil)
        #expect(!again.weeklyLetterUnread)
        #expect(!again.weeklyLetterInMorning)
    }

    @Test func followsPipsObservationsSwitch() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        await f.diary.loadWeeklyLetter()
        f.defaults.set(false, forKey: PipNoticeStore.enabledKey)
        #expect(f.diary.weeklyLetter == nil)
        #expect(!f.diary.weeklyLetterUnread)
        f.defaults.set(true, forKey: PipNoticeStore.enabledKey)
        #expect(f.diary.weeklyLetterUnread)
    }

    @Test func aMorningWithTheSwitchOffDoesNotUseUpTheMorningRow() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        f.defaults.set(false, forKey: PipNoticeStore.enabledKey)
        await f.diary.loadWeeklyLetter(morning: true)
        #expect(f.mark.morningDay == nil)
        f.defaults.set(true, forKey: PipNoticeStore.enabledKey)
        await f.diary.loadWeeklyLetter(morning: true)
        #expect(f.diary.weeklyLetterInMorning)
    }

    @Test func anotherProfileNeverSeesIt() async throws {
        let f = try await fixture(); defer { try? FileManager.default.removeItem(at: f.root) }
        let other = try await f.store.importProfile(snapshot(name: "Synthetic other", meals: false)).head.profile.id
        await f.diary.switchProfile(f.profileID)
        await f.diary.loadWeeklyLetter(morning: true)
        f.diary.markWeeklyLetterOpened()
        await f.diary.switchProfile(other)
        #expect(f.diary.weeklyLetter == nil)
        await f.diary.loadWeeklyLetter(morning: true)
        #expect(f.diary.weeklyLetter == nil, "An empty week has no letter")
        #expect(WeeklyLetterStore(defaults: f.defaults).mark(for: other, week: "2026-12-06") == WeeklyLetterMark(week: "2026-12-06"))
    }

    @Test func pictureIsOneSizeInBothDirections() throws {
        let letter = WeeklyLetter(start: "2026-11-30", end: "2026-12-06", lines: lines)
        for direction in [LayoutDirection.leftToRight, .rightToLeft] {
            let picture = try #require(WeeklyLetterPaper.picture(of: letter, direction: direction))
            #expect(picture.size.width == 408)
            #expect(picture.scale == 3)
            #expect(picture.size.height > 300)
        }
    }
}
