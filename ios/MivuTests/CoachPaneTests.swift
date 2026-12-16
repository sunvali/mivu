import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Mivu

struct CoachPaneTests {
    private static let ownership = DiarySelectionOwnership(identity: CoachTimelineIdentity(profileID: UUID(), timelineGeneration: UUID()), selectionEpoch: 1)
    private let today = UUID(), otherDay = UUID()

    private func meal(_ key: String, day: UUID, date: String? = nil) -> CoachCommittedReceipt {
        CoachCommittedReceipt(operationKey: key, turnID: UUID(), dayID: day, mealID: UUID(), committedRevision: 1, targetLocalDate: date)
    }
    private func weight(_ key: String) -> CoachCommittedReceipt {
        CoachCommittedReceipt(operationKey: key, turnID: UUID(), weightID: UUID(), committedRevision: 1)
    }
    private func landing(seen: Set<String>? = [], _ receipts: [CoachCommittedReceipt], modalOpen: Bool = false) -> CoachPaneLanding {
        CoachPane.landing(seen: seen, receipts: receipts, activeDayID: today, today: "2026-11-14", modalOpen: modalOpen)
    }
    private func turn(_ receipts: [CoachCommittedReceipt]) -> CoachExchangeSummary {
        CoachExchangeSummary(id: UUID(), sequence: 1, capturedAt: Date(timeIntervalSince1970: 0), captureTimeZoneID: "UTC", segmentID: UUID(),
            displayLocalDate: "2026-11-14", displayTimeZoneID: "UTC", text: "Synthetic", state: .completed, photos: [], receipts: receipts)
    }

    @Test func firstObservationNeverJumps() {
        #expect(!landing(seen: nil, [meal("food/a", day: today)]).jumps)
    }

    @Test func seenReceiptsNeverJump() {
        #expect(!landing(seen: ["food/a"], [meal("food/a", day: today)]).jumps)
    }

    @Test func openSheetSkipsTheJump() {
        #expect(!landing([meal("food/a", day: today)], modalOpen: true).jumps)
    }

    @Test func mealOnActiveDayLandsOnToday() {
        #expect(landing([meal("food/a", day: today, date: "2026-11-14")]) == CoachPaneLanding(pane: nil, jumps: true))
    }

    /// The first meal of a day starts that day, so the diary has no active day yet when the receipt arrives.
    @Test func firstMealOfTheDayLandsOnTodayBeforeTheDiaryCatchesUp() {
        let receipt = meal("food/a", day: otherDay, date: "2026-11-14")
        let landing = CoachPane.landing(seen: [], receipts: [receipt], activeDayID: nil, today: "2026-11-14", modalOpen: false)
        #expect(landing == CoachPaneLanding(pane: nil, jumps: true))
    }

    @Test func mealOnAnotherDayLandsOnThatDay() {
        #expect(landing([meal("food/a", day: otherDay, date: "2026-11-10")]) == CoachPaneLanding(pane: .day("2026-11-10"), jumps: true))
    }

    @Test func workoutOnAnotherDayLandsOnThatDay() {
        let workout = CoachCommittedReceipt(operationKey: "workout/a", turnID: UUID(), dayID: otherDay, workoutID: UUID(), committedRevision: 1, targetLocalDate: "2026-11-10")
        #expect(landing([workout]) == CoachPaneLanding(pane: .day("2026-11-10"), jumps: true))
    }

    @Test func weightLandsOnProgress() {
        #expect(landing([weight("weight/2026-11-14")]) == CoachPaneLanding(pane: .progress, jumps: true))
    }

    @Test func deletedWeightDoesNotJump() {
        #expect(!landing([weight("turn/delete_weight/id")]).jumps)
    }

    @Test func goalChangeDoesNotJump() {
        let goal = CoachCommittedReceipt(operationKey: "goal/a", turnID: UUID(), goalID: UUID(), committedRevision: 1)
        #expect(!landing([goal]).jumps)
    }

    @Test func lastNewReceiptWins() {
        #expect(landing([meal("food/a", day: today), weight("weight/2026-11-14")]).pane == .progress)
    }

    @Test func changeToTheOpenRecordKeepsItOpen() {
        let receipt = meal("correct/a", day: today)
        let open = CoachPane.landing(seen: [], receipts: [receipt], activeDayID: today, today: "2026-11-14", modalOpen: false, showing: .meal(receipt.mealID!))
        #expect(!open.jumps)
        let other = CoachPane.landing(seen: [], receipts: [receipt], activeDayID: today, today: "2026-11-14", modalOpen: false, showing: .meal(UUID()))
        #expect(other == CoachPaneLanding(pane: nil, jumps: true))
    }

    /// Coach deleting the meal that is open would leave "Meal unavailable" in the pane.
    @Test func removalOfTheOpenRecordReturnsToToday() {
        let id = UUID()
        let removal = CoachCommittedReceipt(operationKey: "turn/delete_meal/\(id)", turnID: UUID(), dayID: today, mealID: id, committedRevision: 2)
        let landing = CoachPane.landing(seen: [], receipts: [removal], activeDayID: today, today: "2026-11-14", modalOpen: false, showing: .meal(id))
        #expect(landing == CoachPaneLanding(pane: nil, jumps: true))
    }

    private func observe(_ memory: inout CoachPaneMemory, _ owner: CoachTimelineIdentity, _ receipts: [CoachCommittedReceipt], modalOpen: Bool = false) -> CoachPaneLanding {
        memory.observe(owner: owner, receipts: receipts, activeDayID: today, today: "2026-11-14", modalOpen: modalOpen, showing: nil)
    }

    /// Another profile's latest turn is not a change Coach just made.
    @Test func switchingProfileNeverJumps() {
        let first = CoachTimelineIdentity(profileID: UUID(), timelineGeneration: UUID())
        let second = CoachTimelineIdentity(profileID: UUID(), timelineGeneration: UUID())
        var memory = CoachPaneMemory()
        #expect(!observe(&memory, first, [weight("a/weight/1")]).jumps)
        #expect(!observe(&memory, second, [weight("b/weight/1")]).jumps)
        #expect(observe(&memory, second, [weight("b/weight/1"), weight("b/weight/2")]).pane == .progress)
    }

    /// Skipped, not queued: the change that arrived under an open sheet never moves the pane afterwards.
    @Test func skippedChangeNeverJumpsLater() {
        let owner = CoachTimelineIdentity(profileID: UUID(), timelineGeneration: UUID())
        var memory = CoachPaneMemory()
        _ = observe(&memory, owner, [])
        #expect(!observe(&memory, owner, [weight("a/weight/1")], modalOpen: true).jumps)
        #expect(!observe(&memory, owner, [weight("a/weight/1")]).jumps)
    }

    // Quick prompts cover today and progress, so only a past day gets a follow-up.
    @Test func consultedProgressOrTodayOffersNothing() {
        #expect(CoachReplyLines.followUps(for: turn([weight("weight/2026-11-14")]), consulted: [.progress, .day("2026-11-14")], today: "2026-11-14") == [])
    }

    @Test func consultedOtherDayOffersThatDay() {
        #expect(CoachReplyLines.followUps(for: turn([]), consulted: [.day("2026-11-10")], today: "2026-11-14") == [.day("2026-11-10")])
    }

    @Test func followUpsHaveNoDuplicates() {
        #expect(CoachReplyLines.followUps(for: turn([]), consulted: [.day("2026-11-10"), .day("2026-11-10")], today: "2026-11-14") == [.day("2026-11-10")])
    }

    @Test func followUpsNameTheirPane() {
        #expect(CoachReplyLines.FollowUp.day("2026-11-10").pane == .day("2026-11-10"))
    }

    @Test @MainActor func foodItemEditDraftPreservesUnsavedEditsAndValidates() {
        let mealID = UUID()
        let item = FoodItem(name: "Eggs", quantity: 2, unit: "egg", nutrition: NutritionValues(kcal: 140, carbs: 1, protein: 12, fat: 10),
                            provenance: .estimate, reference: "Synthetic")
        let draft = FoodItemEditDraft(ownership: Self.ownership, restoreGeneration: 0, mealID: mealID, item: item, revision: 3, submissionID: nil, plan: nil)
        #expect(!draft.hasChanges)
        draft.quantity = "3"
        draft.name = "Scrambled eggs"
        draft.setNutrient("kcal", to: "230")
        draft.showDetails = true
        #expect(draft.hasChanges)
        #expect(draft.explicitNutrients == ["kcal"])
        #expect(draft.edited?.name == "Scrambled eggs")
        #expect(draft.edited?.quantity == 3)
        #expect(draft.edited?.nutrition.kcal == 230)
        #expect(draft.showDetails)
    }

    @Test @MainActor func foodItemEditHostPreservesActiveDraftAcrossPaneChangesAndClearsOnOwnerChange() {
        let mealID = UUID()
        let item = FoodItem(name: "Bread", quantity: 3, unit: "slice", nutrition: NutritionValues(kcal: 240))
        let host = FoodItemEditHost()
        host.active = FoodItemEditDraft(ownership: Self.ownership, restoreGeneration: 0, mealID: mealID, item: item, revision: 1, submissionID: nil, plan: nil)
        let active = host.active
        #expect(active != nil)
        active?.quantity = "4.5"
        active?.name = "Sourdough"
        // Moving the same meal between upright push and sideways side pane keeps the open draft intact.
        host.reconcile(pane: .meal(mealID))
        #expect(host.active === active)
        #expect(host.active?.quantity == "4.5")
        #expect(host.active?.name == "Sourdough")
        // Switching away from that meal clears the draft.
        host.reconcile(pane: nil)
        #expect(host.active == nil)
    }

    @Test @MainActor func staleFoodItemEditorRefusesAfterRestoreOrProfileSwitchWithIdenticalIDs() async throws {
        let item = FoodItem(name: "Eggs", quantity: 2, unit: "egg", nutrition: NutritionValues(kcal: 140), provenance: .estimate, reference: "Synthetic")
        let other = FoodItem(name: "Toast", quantity: 1, unit: "slice", nutrition: NutritionValues(kcal: 80), provenance: .estimate, reference: "Synthetic")
        let day = TrackingDay(localDate: "2026-11-17", timeZoneID: "UTC", startAt: Date(timeIntervalSince1970: 1_794_900_000))
        let meal = DiaryMeal(id: UUID(), dayID: day.id, capturedAt: day.startAt, eatenAt: day.startAt, revision: 1, items: [item, other])
        let snapshot = DiarySnapshot(revision: 1, profile: DiaryProfile(name: "Synthetic", timeZoneID: "UTC"), days: [day], meals: [meal], activeDayID: day.id)
        let fixture = try CaptureFixture(snapshot: snapshot)
        defer { fixture.remove() }
        let store = DiaryStore(directory: fixture.root)
        _ = try await store.selectProfile(fixture.profileID)
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        func open() throws -> FoodItemEditDraft {
            try #require(FoodItemEditDraft(model: diary, mealID: meal.id, item: item, revision: 1, submissionID: nil, plan: nil))
        }
        func items() -> [String] { diary.meal(meal.id)?.items.map(\.name) ?? [] }
        var edited = item; edited.name = "Poached eggs"

        // A same-profile restore brings back identical meal, item and revision IDs; the open editor still belongs to before.
        let beforeRestore = try open()
        #expect(await diary.importArchive(try await store.snapshotForExport()))
        #expect(!beforeRestore.isCurrent(in: diary))
        #expect(await !beforeRestore.save(edited, explicitNutrients: [], in: diary))
        #expect(await !beforeRestore.deleteFood(in: diary))
        #expect(await !beforeRestore.deleteMeal(in: diary))
        await diary.loadMeal(meal.id)
        #expect(items() == ["Eggs", "Toast"])

        // Leaving for another profile and coming back is a new selection, even though every ID matches again.
        let beforeSwitch = try open()
        let original = fixture.profileID
        await diary.createProfile(name: "Synthetic B")
        await diary.switchProfile(original)
        #expect(diary.selection?.identity.profileID == original)
        #expect(!beforeSwitch.isCurrent(in: diary))
        #expect(await !beforeSwitch.save(edited, explicitNutrients: [], in: diary))
        #expect(await !beforeSwitch.deleteMeal(in: diary))
        await diary.loadMeal(meal.id)
        #expect(items() == ["Eggs", "Toast"])

        // A fresh editor still saves normally.
        let fresh = try open()
        #expect(fresh.isCurrent(in: diary))
        #expect(await fresh.save(edited, explicitNutrients: [], in: diary))
        #expect(items() == ["Poached eggs", "Toast"])
    }

    @Test @MainActor func hostedFoodItemEditorSurvivesCoachSplitFlip() async throws {
        let mealID = UUID()
        let item = FoodItem(name: "Eggs", quantity: 2, unit: "egg", nutrition: NutritionValues(kcal: 140, protein: 12),
                            provenance: .estimate, reference: "Synthetic")
        let day = TrackingDay(localDate: "2026-11-17", timeZoneID: "UTC", startAt: Date(timeIntervalSince1970: 1_794_900_000))
        let meal = DiaryMeal(id: mealID, dayID: day.id, capturedAt: day.startAt, eatenAt: day.startAt, revision: 1,
                             items: [item])
        let snapshot = DiarySnapshot(revision: 1, profile: DiaryProfile(name: "Synthetic", timeZoneID: "UTC"),
                                     days: [day], meals: [meal], activeDayID: day.id)
        let fixture = try CaptureFixture(snapshot: snapshot)
        defer { fixture.remove() }
        let store = DiaryStore(directory: fixture.root)
        _ = try await store.selectProfile(fixture.profileID)
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)

        let state = CoachSplitHarnessState(mealID: mealID)
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = scene.effectiveGeometry.coordinateSpace.bounds
        let controller = UIHostingController(rootView: CoachSplitHarnessView(model: diary, state: state))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true; window.rootViewController = nil }

        state.host.active = FoodItemEditDraft(ownership: Self.ownership, restoreGeneration: 0, mealID: mealID, item: item, revision: 1, submissionID: nil, plan: nil)
        state.host.active?.quantity = "3.5"
        state.host.active?.name = "Poached eggs"
        state.host.active?.setNutrient("kcal", to: "245")
        let presented = await eventually { controller.presentedViewController != nil }
        #expect(presented)

        // Flip upright pushed meal -> sideways side pane.
        state.wide = true
        try await Task.sleep(for: .milliseconds(350))
        #expect(state.pane == .meal(mealID), "\(state.log)")
        #expect(controller.presentedViewController != nil)
        #expect(state.host.active?.quantity == "3.5")
        #expect(state.host.active?.name == "Poached eggs")
        #expect(state.host.active?.kcal == "245")

        // Flip sideways side pane -> upright pushed meal.
        state.wide = false
        try await Task.sleep(for: .milliseconds(350))
        #expect(state.pane == .meal(mealID), "\(state.log)")
        #expect(controller.presentedViewController != nil)
        #expect(state.host.active?.quantity == "3.5")
        #expect(state.host.active?.name == "Poached eggs")
        #expect(state.host.active?.kcal == "245")
        // A late pop from before the flip must not leave upright without the meal beneath the editor.
        #expect(await eventually { state.pushedShown })
    }

    @MainActor private func eventually(_ condition: () -> Bool, timeout: TimeInterval = 5) async -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while !condition(), Date() < deadline { try? await Task.sleep(for: .milliseconds(20)) }
        return condition()
    }
}

@MainActor @Observable private final class CoachSplitHarnessState {
    var wide = false
    var pane: CoachPane?
    var host = FoodItemEditHost()
    var log: [String] = []
    /// Mirrors `CoachView.showingDetail`: only a pop of the screen on show clears the pane.
    var pushedShown = false
    init(mealID: UUID) { pane = .meal(mealID) }
}

private struct CoachSplitHarnessView: View {
    let model: DiaryViewModel
    @Bindable var state: CoachSplitHarnessState
    var body: some View {
        DuoBeside(secondaryLeading: true, primaryFills: .constant(false)) {
            NavigationStack {
                Color.clear.navigationDestination(item: Binding(
                    get: { state.wide ? nil : state.pane },
                    set: { state.log.append("P set \(String(describing: $0)) wide=\(state.wide)"); if $0 == nil, !state.wide, state.pushedShown { state.pane = nil } }
                )) { pane in
                    if case .meal(let id) = pane {
                        MealDetailView(model: model, mealID: id).environment(\.foodItemEditHost, state.host)
                            .onAppear { state.pushedShown = true }
                    }
                }
                .onChange(of: state.wide ? nil : state.pane) { _, destination in
                    if destination == nil { state.pushedShown = false }
                }
            }
        } secondary: {
            NavigationStack {
                Color.clear.navigationDestination(item: Binding(
                    get: { state.pane },
                    set: { state.log.append("S set \(String(describing: $0)) wide=\(state.wide)"); if $0 == nil, state.wide { state.pane = nil } }
                )) { pane in
                    if case .meal(let id) = pane { MealDetailView(model: model, mealID: id).environment(\.foodItemEditHost, state.host) }
                }
            }
        }
        .environment(\.isWideLayout, state.wide)
        .onChange(of: state.pane) { _, pane in state.host.reconcile(pane: pane) }
        .sheet(item: $state.host.active) { draft in
            FoodItemEditorSheet(model: model, draft: draft, openChat: OpenDiaryCoachAction(),
                                onDismissMeal: { if state.pane == .meal(draft.mealID) { state.pane = nil } },
                                onClose: { state.host.clear() })
        }
    }
}
