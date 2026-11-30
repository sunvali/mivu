import XCTest

@MainActor final class FoodCheckUITests: XCTestCase {
    func testCeliacChipMarksLoggedFoodsAndExplainsWhy() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-navigation-start-today", "--coach-inference-fixture", "--proof-english"]
        app.launch()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 15))

        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        let preferences = app.buttons["Diary preferences"]
        for _ in 0..<6 where !preferences.isHittable { app.swipeUp() }
        preferences.tap()
        let celiac = app.buttons["dietChip-Celiac"]
        XCTAssertTrue(celiac.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["foodWatchNote"].exists, "Nothing about gluten until a watched chip is on")
        XCTAssertGreaterThanOrEqual(celiac.frame.height, 44)
        celiac.tap()
        XCTAssertTrue(celiac.isSelected && app.staticTexts["foodWatchNote"].waitForExistence(timeout: 5))
        let save = app.buttons["Save preferences"]
        for _ in 0..<4 where !save.isHittable { app.swipeUp() }
        save.tap()
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.buttons["doneSettings"].waitForExistence(timeout: 5)); app.buttons["doneSettings"].tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 5), "Saved chips leave no unsaved-changes prompt")

        app.tabBars.buttons["Coach"].tap()
        let input = app.textFields["coachInput"]; XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap(); input.typeText("Synthetic meal"); app.buttons["coachSend"].tap()
        let rows = app.descendants(matching: .any).matching(identifier: "coachReceiptQuantity")
        for label in ["No gluten expected", "Gluten", "May contain gluten"] {
            XCTAssertTrue(rows.matching(NSPredicate(format: "label ENDSWITH %@", ", " + label)).firstMatch.waitForExistence(timeout: 20), "The card marks a food: \(label)")
        }

        app.tabBars.buttons["Diary"].tap()
        let meal = app.buttons["historyMeal"].firstMatch
        XCTAssertTrue(meal.waitForExistence(timeout: 10)); meal.tap()
        let marks = app.buttons.matching(identifier: "foodCheckMark")
        XCTAssertTrue(marks.firstMatch.waitForExistence(timeout: 10))
        let gluten = marks.matching(NSPredicate(format: "label == %@", "Gluten")).firstMatch
        XCTAssertGreaterThanOrEqual(gluten.frame.height, 44)
        gluten.tap()
        XCTAssertTrue(app.staticTexts["Bread is usually made with wheat."].waitForExistence(timeout: 5))
        app.buttons["foodCheckTellPip"].tap()
        XCTAssertTrue(app.buttons["coachReplyCancel"].waitForExistence(timeout: 10), "Coach opens quoting the food to correct")
    }
}
