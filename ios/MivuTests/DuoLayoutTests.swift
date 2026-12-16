import SwiftUI
import Testing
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
    }
}
