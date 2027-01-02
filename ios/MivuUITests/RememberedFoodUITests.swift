import XCTest

@MainActor final class RememberedFoodUITests: XCTestCase {
    /// Correct bread, let Pip remember it, see it used for the next meal, and delete it in Settings.
    func testACorrectionIsRememberedUsedAndDeleted() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-inference-fixture", "--proof-english"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Coach"].waitForExistence(timeout: 15))
        func say(_ text: String) {
            let input = app.textFields["coachInput"]
            XCTAssertTrue(input.waitForExistence(timeout: 5)); input.tap(); input.typeText(text)
            let send = app.buttons["coachSend"]
            XCTAssertTrue(send.wait(for: \.isHittable, toEqual: true, timeout: 5)); send.tap()
        }
        let value = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Your value: 90 kcal per slice")).firstMatch
        say("Eggs, bread and salad")
        XCTAssertTrue(app.buttons["coachUndo"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["rememberFood"].exists, "Nothing was corrected yet")

        say("Bread is 90 kcal per slice")
        let remember = app.buttons["rememberFood"]
        XCTAssertTrue(remember.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Use 90 kcal per slice for Bread from now on?"].exists)
        XCTAssertGreaterThanOrEqual(remember.frame.height, 44)
        remember.tap()
        XCTAssertTrue(app.buttons["changeRememberedFood"].waitForExistence(timeout: 5))
        XCTAssertFalse(value.exists)

        say("Eggs, bread and salad again")
        XCTAssertTrue(value.waitForExistence(timeout: 10), "270 kcal for three slices comes from the remembered value")
        XCTAssertFalse(app.buttons["changeRememberedFood"].exists, "The offer stays on the newest exchange only")

        app.buttons["profileSettings"].tap()
        let row = app.buttons["rememberedFoods"]
        // The list is lazy and the open Duo shows less of it, so drag a little at a time.
        for _ in 0..<12 where !row.exists || !row.isHittable {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -220)))
        }
        row.tap()
        let food = app.buttons["rememberedFood"]
        XCTAssertTrue(food.waitForExistence(timeout: 5)); XCTAssertTrue(food.label.contains("90 kcal per slice"))
        food.tap()
        app.buttons["deleteRememberedFood"].tap()
        XCTAssertTrue(food.waitForNonExistence(timeout: 5))
    }
}
