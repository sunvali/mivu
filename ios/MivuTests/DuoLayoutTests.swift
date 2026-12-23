import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Mivu

struct DuoLayoutTests {
    @Test func uprightInnerDisplayIsNotWide() {
        #expect(!DuoLayout.isWide(size: CGSize(width: 669, height: 951), horizontal: .regular, typeSize: .large))
    }

    @Test func sidewaysInnerDisplayIsWide() {
        #expect(DuoLayout.isWide(size: CGSize(width: 951, height: 669), horizontal: .regular, typeSize: .large))
    }

    @Test func compactWidthIsNeverWide() {
        #expect(!DuoLayout.isWide(size: CGSize(width: 951, height: 669), horizontal: .compact, typeSize: .large))
    }

    @Test func accessibilitySizesStaySingleColumn() {
        #expect(!DuoLayout.isWide(size: CGSize(width: 951, height: 669), horizontal: .regular, typeSize: .accessibility3))
    }

    @Test func outerDisplayIsNotWide() {
        #expect(!DuoLayout.isWide(size: CGSize(width: 466, height: 678), horizontal: .compact, typeSize: .large))
    }

    @Test func noFoldIsFlat() {
        #expect(DuoLayout.posture(fold: nil) == .flat)
    }

    @Test func uprightCreaseIsBook() {
        #expect(DuoLayout.posture(fold: CGRect(x: 470, y: 0, width: 12, height: 669)) == .book)
    }

    @Test func levelCreaseIsTable() {
        #expect(DuoLayout.posture(fold: CGRect(x: 0, y: 470, width: 669, height: 12)) == .table)
    }

    private let first = UUID(), second = UUID()

    @Test func firstLoadHighlightsNothing() {
        #expect(DuoLayout.changedMeal(previous: nil, current: [first: 1]) == nil)
    }

    @Test func newMealIsTheChange() {
        #expect(DuoLayout.changedMeal(previous: [first: 1], current: [first: 1, second: 1]) == second)
    }

    @Test func correctedMealIsTheChange() {
        #expect(DuoLayout.changedMeal(previous: [first: 1, second: 1], current: [first: 1, second: 2]) == second)
    }

    @Test func unchangedOrDeletedMealsAreNoChange() {
        #expect(DuoLayout.changedMeal(previous: [first: 1, second: 1], current: [first: 1]) == nil)
    }

    @Test func shortWindowIsTheClosedDuoOrSmaller() {
        #expect(DuoLayout.isShort(height: 678))
        #expect(!DuoLayout.isShort(height: 874))
        #expect(!DuoLayout.isShort(height: 0)) // not measured yet
    }

    @Test func scrollAnchorIsTheFirstVisibleInScreenOrder() {
        #expect(DuoLayout.firstVisible(["summary", "meal-a", "meal-b", "weight"], visible: ["weight", "meal-b"]) == "meal-b")
        #expect(DuoLayout.firstVisible(["summary"], visible: []) == nil)
        #expect(DuoLayout.firstVisible(["summary", "weight"], visible: ["summary", "weight"]) == nil, "At the top nothing scrolls, so the controls above stay in view")
    }

    @Test func progressDayPanelLivesInSecondaryPaneForSidewaysAndTableSplits() {
        #expect(!DiaryProgressView.placesDayPanelInSecondary(splitAxis: nil))
        #expect(DiaryProgressView.placesDayPanelInSecondary(splitAxis: .horizontal))
        #expect(DiaryProgressView.placesDayPanelInSecondary(splitAxis: .vertical))
    }

    @Test @MainActor func shortTodayAccessibilityHeroShowsRemainingEnergyAndProtein() {
        let totals = NutritionTotals(kcal: 420, carbs: 30, protein: 42, fat: 14, unknownItemCount: 0)
        let left = "1,180 kcal left · 78 g protein left"
        func measure(isShort: Bool, width: CGFloat) -> CGSize {
            let view = VStack(alignment: .leading, spacing: 6) {
                TodayIntakeHero(totals: totals, hasDay: true, isShort: isShort, leftToday: left,
                                used: nil, budget: nil, animateNumeric: false,
                                companionArt: Color.clear.frame(width: 68, height: 68),
                                portionSwitch: EmptyView())
            }
            .environment(\.dynamicTypeSize, .accessibility5)
            let host = UIHostingController(rootView: view)
            return host.sizeThatFits(in: CGSize(width: width, height: 2000))
        }

        // At accessibility size, the short-screen hero renders todayLeft (growing taller than when omitted).
        let shortWide = measure(isShort: true, width: 420)
        let tallWide = measure(isShort: false, width: 420)
        #expect(shortWide.height > tallWide.height + 15, "Short accessibility hero must render todayLeft (\(shortWide.height) vs \(tallWide.height))")

        // Narrower widths cause todayLeft to wrap onto additional lines instead of clipping/truncating on one line.
        let shortNarrow = measure(isShort: true, width: 200)
        let tallNarrow = measure(isShort: false, width: 200)
        let extraWide = shortWide.height - tallWide.height
        let extraNarrow = shortNarrow.height - tallNarrow.height
        #expect(extraNarrow > extraWide + 15, "todayLeft must wrap at narrow accessibility widths (\(extraNarrow) vs \(extraWide))")
    }
}
