import Foundation
import Testing
@testable import Mivu

struct DayTests {
    static func date(_ value: String) -> Date { ISO8601DateFormatter().date(from: value)! }
    static func ready(zone: String = "Asia/Jerusalem", at: String = "2026-10-10T09:00:00Z") async throws -> (DiaryStore, DiaryProfile, TrackingDay) {
        let store = DiaryStore(directory: DiaryTests.directory())
        let profile = DiaryProfile(name: "Synthetic", timeZoneID: zone)
        _ = try await store.createProfile(profile)
        let day = try await store.startDay(at: date(at))
        return (store, profile, day)
    }
    @Test func wakingDateCountsTheHoursBeforeTheCutoffForTheDayBefore() {
        #expect(wakingDateLabel(Self.date("2026-10-11T01:30:00Z"), zone: "UTC", cutoffHour: 4) == "2026-10-10")
        #expect(wakingDateLabel(Self.date("2026-10-11T04:00:00Z"), zone: "UTC", cutoffHour: 4) == "2026-10-11")
        #expect(wakingDateLabel(Self.date("2026-10-11T01:30:00Z"), zone: "UTC", cutoffHour: 0) == "2026-10-11")
    }
    @Test func wakingDateFollowsTheLocalClockAcrossDaylightSavingChanges() {
        // 04:30 on the spring-forward morning is past the cutoff; 03:30 on the fall-back morning is not.
        #expect(wakingDateLabel(Self.date("2027-03-14T08:30:00Z"), zone: "America/New_York", cutoffHour: 4) == "2027-03-14")
        #expect(wakingDateLabel(Self.date("2027-11-07T08:30:00Z"), zone: "America/New_York", cutoffHour: 4) == "2027-11-06")
    }
    @Test func lateFoodStaysInTheWakingDayAndTheCutoffStartsTheNextWithoutAsking() async throws {
        let (store, _, day) = try await Self.ready()
        #expect(try await store.dayAssignment(at: Self.date("2026-10-10T22:30:00Z")) == .existing(day.id))
        #expect(try await store.dayAssignment(at: Self.date("2026-10-11T00:59:59Z")) == .existing(day.id))
        #expect(try await store.dayAssignment(at: Self.date("2026-10-11T01:00:00Z")) == .newDay)
        #expect(try await store.startDay(at: Self.date("2026-10-11T01:00:00Z")).localDate == "2026-10-11")
    }
    @Test func earlyMorningCaptureLetsCoachJudgeTheNightBefore() {
        let early = WakingDayInstruction.text(capturedAt: Self.date("2026-10-11T05:30:00Z"), zone: "UTC", cutoffHour: 4)
        #expect(early.contains("alcohol") && early.contains("(2026-10-10)") && early.contains("belongs to 2026-10-11"))
        let late = WakingDayInstruction.text(capturedAt: Self.date("2026-10-11T07:00:00Z"), zone: "UTC", cutoffHour: 4)
        #expect(late == "The current waking day is 2026-10-11; log new intake to it unless the person names another day.")
        #expect(WakingDayInstruction.text(capturedAt: Self.date("2026-10-11T01:30:00Z"), zone: "UTC", cutoffHour: 4).contains("2026-10-10"))
    }
    static func coachContext(open: TrackingDay?, at: String, zone: String) -> CoachContext {
        CoachContext(profile: DiaryProfile(name: "Synthetic", timeZoneID: zone), capturedAt: date(at), captureTimeZoneID: zone,
                     activeDayID: open?.id, days: open.map { [$0] } ?? [], meals: [], weights: [], recentTurns: [])
    }
    @Test func travelContextNamesLocalTimeAndOpenDay() {
        let open = TrackingDay(localDate: "2026-11-17", timeZoneID: "Asia/Jerusalem", startAt: Self.date("2026-11-17T05:00:00Z"))
        let text = WakingDayInstruction.text(context: Self.coachContext(open: open, at: "2026-11-17T20:10:00Z", zone: "America/New_York"))
        #expect(text.contains("Local time 15:10 in New York") && text.contains("arrived from Jerusalem") && text.contains("2026-11-17"))
        #expect(text.hasPrefix("The current waking day is 2026-11-17;"))
    }
    @Test func honoluluTodayIsTheOpenDay() {
        let open = TrackingDay(localDate: "2026-11-18", timeZoneID: "Asia/Tokyo", startAt: Self.date("2026-11-17T20:00:00Z"))
        let text = WakingDayInstruction.text(context: Self.coachContext(open: open, at: "2026-11-18T06:00:00Z", zone: "Pacific/Honolulu"))
        #expect(text.contains("The current waking day is 2026-11-18"))
    }
    @Test func sameZoneContextIsUnchanged() {
        let open = TrackingDay(localDate: "2026-10-11", timeZoneID: "UTC", startAt: Self.date("2026-10-11T04:00:00Z"))
        for at in ["2026-10-11T07:00:00Z", "2026-10-11T05:30:00Z"] {
            #expect(WakingDayInstruction.text(context: Self.coachContext(open: open, at: at, zone: "UTC"), cutoffHour: 4)
                    == WakingDayInstruction.text(capturedAt: Self.date(at), zone: "UTC", cutoffHour: 4))
        }
        #expect(WakingDayInstruction.text(context: Self.coachContext(open: nil, at: "2026-10-11T07:00:00Z", zone: "UTC"), cutoffHour: 4)
                == WakingDayInstruction.text(capturedAt: Self.date("2026-10-11T07:00:00Z"), zone: "UTC", cutoffHour: 4))
    }
    @Test func explicitStartBeforeTheCutoffOpensTheCalendarDateOnce() async throws {
        let (store, _, day) = try await Self.ready(zone: "UTC")
        let next = try await store.startDay(at: Self.date("2026-10-11T01:30:00Z"))
        #expect(next.id != day.id && next.localDate == "2026-10-11")
        #expect(try await store.dayAssignment(at: Self.date("2026-10-11T02:00:00Z")) == .existing(next.id))
        #expect(try await store.dayAssignment(at: Self.date("2026-10-11T09:00:00Z")) == .existing(next.id))
    }
    @Test func startDayAndMorningWeightAreIdempotent() async throws {
        let (store, _, oldDay) = try await Self.ready()
        let morning = Self.date("2026-10-11T09:00:00Z")
        let day = try await store.startDay(at: morning)
        #expect(try await store.startDay(at: morning).id == day.id)
        let weight = try await store.recordWeight(value: 70, at: morning)
        let second = try await store.recordWeight(value: 71, at: morning)
        let snapshot = try await store.snapshotForExport()
        #expect(weight.id == second.id)
        #expect(snapshot.days.count == 2)
        #expect(snapshot.weights.count == 1)
        #expect(snapshot.weights[0].value == 71)
        #expect(snapshot.days.first { $0.id == oldDay.id }?.completeness == .unknown)
    }
    @Test func DSTNightStaysInTheWakingDay() async throws {
        let (store, _, day) = try await Self.ready(zone: "America/New_York", at: "2026-10-31T12:00:00Z")
        #expect(try await store.dayAssignment(at: Self.date("2026-11-01T05:30:00Z")) == .existing(day.id))
        #expect(try await store.startDay(at: Self.date("2026-11-01T12:00:00Z")).localDate == "2026-11-01")
    }
    @Test func moveUpdatesBothDayTotalsAndCompletenessStaysIndependent() async throws {
        let (store, _, oldDay) = try await Self.ready()
        let meal = try await capturedMeal(store, text: "apple", photos: [], reviewFirst: false, dayID: oldDay.id)
        try await store.processPending()
        try await store.setCompleteness(dayID: oldDay.id, .partial)
        let newDay = try await store.startDay(at: Self.date("2026-10-11T09:00:00Z"))
        try await store.moveMeal(meal.id, to: newDay.id)
        let snapshot = try await store.snapshotForExport()
        #expect(snapshot.totals(dayID: oldDay.id).kcal == nil)
        #expect(snapshot.totals(dayID: newDay.id).kcal == 95)
        #expect(snapshot.days.first { $0.id == oldDay.id }?.completeness == .partial)
        try await store.setCompleteness(dayID: oldDay.id, .complete)
        #expect(try await store.snapshotForExport().totals(dayID: oldDay.id).kcal == 0)
    }
    @Test func confirmedEmptyDayWithPendingCaptureNeverReportsZero() async throws {
        let (store, _, day) = try await Self.ready()
        try await store.setCompleteness(dayID: day.id, .complete)
        _ = try await capturedMeal(store, text: "apple", photos: [], reviewFirst: true, dayID: day.id)
        #expect(try await store.snapshotForExport().totals(dayID: day.id).kcal == nil)
        try await store.processPending()
        #expect(try await store.snapshotForExport().totals(dayID: day.id).kcal == nil)
    }

}
