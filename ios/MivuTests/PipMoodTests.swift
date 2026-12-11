import Foundation
import Testing
@testable import Mivu

@Suite struct PipMoodTests {
    static let utc = TimeZone(identifier: "UTC")!
    /// A clock time on 20 October 2026, UTC.
    static func at(_ hour: Int, _ minute: Int = 0) -> Date {
        ISO8601DateFormatter().date(from: String(format: "2026-10-20T%02d:%02d:00Z", hour, minute))!
    }
    /// A synthetic day with a 2,000 kcal target that rolls over at 04:00 tomorrow.
    static func day(eaten: Double = 0, loggedAt: Date? = nil, usual: [Int]? = nil) -> WidgetSnapshot {
        WidgetSnapshot(day: "2026-10-20", eaten: eaten, target: 2000, hasDiary: true, rolloverAt: at(4).addingTimeInterval(86_400),
                       writtenAt: at(4), lastLoggedAt: loggedAt, usualMealMinutes: usual)
    }
    func mood(_ snapshot: WidgetSnapshot?, _ hour: Int, _ minute: Int = 0) -> PipMood {
        PipMood.choose(snapshot, at: Self.at(hour, minute), zone: Self.utc)
    }

    @Test func helloInTheMorningUntilSomethingIsLogged() {
        #expect(mood(Self.day(), 8) == .hello)
        #expect(mood(Self.day(), 11) == .content)
        #expect(mood(Self.day(eaten: 300, loggedAt: Self.at(6)), 8) == .content)
    }

    @Test func noDiaryWavesAtAnyHour() {
        var empty = Self.day(); empty.hasDiary = false
        #expect(mood(nil, 15) == .hello && mood(empty, 23) == .hello)
    }

    @Test func hungryAroundAUsualMealTime() {
        let day = Self.day(usual: [13 * 60])
        #expect(mood(day, 12, 29) == .content)
        #expect(mood(day, 12, 30) == .hungry && mood(day, 14, 29) == .hungry)
        #expect(mood(day, 14, 30) == .content)
        // The person's own times replace the defaults, and breakfast beats the morning hello.
        #expect(mood(day, 19) == .content && mood(Self.day(usual: [8 * 60]), 8) == .hungry)
    }

    @Test func lunchAndDinnerAreTheDefaultMealTimes() {
        #expect(mood(Self.day(), 13) == .hungry && mood(Self.day(), 19) == .hungry && mood(Self.day(), 16) == .content)
    }

    @Test func loggingAroundTheMealStopsHungry() {
        #expect(mood(Self.day(eaten: 400, loggedAt: Self.at(11, 45)), 13) == .content)
        #expect(mood(Self.day(eaten: 400, loggedAt: Self.at(11)), 13) == .hungry)
    }

    @Test func yumForAnHourAfterLoggingEvenAtNight() {
        let lunch = Self.day(eaten: 500, loggedAt: Self.at(12))
        #expect(mood(lunch, 12) == .yum && mood(lunch, 12, 59) == .yum && mood(lunch, 13) == .content)
        let late = Self.day(eaten: 500, loggedAt: Self.at(22, 30))
        #expect(mood(late, 22, 45) == .yum && mood(late, 23, 30) == .goodNight)
    }

    @Test func aDamagedLoggedTimeIsIgnoredInsteadOfCrashingTheWidget() {
        #expect(mood(Self.day(loggedAt: Date(timeIntervalSinceReferenceDate: 1e300)), 8) == .hello)
        #expect(mood(Self.day(loggedAt: .distantPast), 13) == .hungry)
    }

    @Test func goodNightFromTenUntilFour() {
        #expect(mood(Self.day(), 21, 59) != .goodNight)
        #expect(mood(Self.day(), 22) == .goodNight && mood(Self.day(), 3, 59) == .goodNight)
        #expect(mood(Self.day(), 4) == .hello)
    }

    @Test func proudNearTheTargetAndNeverHungryOnceThere() {
        let logged = Self.at(9)
        #expect(mood(Self.day(eaten: 1799, loggedAt: logged), 16) == .content)
        #expect(mood(Self.day(eaten: 1800, loggedAt: logged), 16) == .proud && mood(Self.day(eaten: 2200, loggedAt: logged), 16) == .proud)
        // Over the target Pip stays content: no sad pose, and no nudge to eat at dinner time.
        #expect(mood(Self.day(eaten: 2201, loggedAt: logged), 16) == .content && mood(Self.day(eaten: 2600, loggedAt: logged), 19) == .content)
        #expect(mood(Self.day(eaten: 1900, loggedAt: logged), 19) == .proud)
        // Without a target there is nothing to be near.
        var free = Self.day(eaten: 1900, loggedAt: logged); free.target = nil
        #expect(mood(free, 16) == .content)
    }

    @Test func hoursAreReadInTheGivenZone() throws {
        // 20:00 UTC is 23:00 in Jerusalem.
        #expect(PipMood.choose(Self.day(), at: Self.at(20), zone: try #require(TimeZone(identifier: "Asia/Jerusalem"))) == .goodNight)
    }

    @Test func timelineHasAMomentAtEachChangeForADay() {
        let stored = Self.day(eaten: 300, loggedAt: Self.at(8), usual: [13 * 60])
        let moments = PipMood.timeline(stored, from: Self.at(10, 7), zone: Self.utc)
        let tomorrow = Self.at(4).addingTimeInterval(86_400)
        #expect(moments.map(\.mood) == [.content, .hungry, .content, .goodNight, .hello])
        #expect(moments.map(\.date) == [Self.at(10, 7), Self.at(12, 30), Self.at(14, 30), Self.at(22), tomorrow])
        // The new day starts empty, so Pip greets it.
        #expect(moments.last?.snapshot?.eaten == 0 && moments.last?.snapshot?.lastLoggedAt == nil)
        #expect(moments.dropLast().allSatisfy { $0.snapshot == stored })
    }

    @Test func timelineEndsYumAnHourAfterLoggingNotAtTheNextQuarter() {
        let moments = PipMood.timeline(Self.day(eaten: 500, loggedAt: Self.at(15, 7)), from: Self.at(15, 8), zone: Self.utc)
        #expect(moments.prefix(2).map(\.mood) == [.yum, .content])
        #expect(moments.prefix(2).map(\.date) == [Self.at(15, 8), Self.at(16, 7)])
    }

    @Test func timelineWithoutASnapshotIsOneWave() {
        let moments = PipMood.timeline(nil, from: Self.at(10), zone: Self.utc)
        #expect(moments == [PipMood.Moment(date: Self.at(10), snapshot: nil, mood: .hello)])
    }
}
