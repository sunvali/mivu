import XCTest

@MainActor final class FoodCheckUITests: XCTestCase {
    /// Kept in the result bundle for design review.
    private func keep(_ name: String, _ app: XCUIApplication) {
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways; add(shot)
    }
    func testCeliacChipMarksLoggedFoodsAndExplainsWhyInDarkMode() {
        XCUIDevice.shared.appearance = .dark
        defer { XCUIDevice.shared.appearance = .light }
        testCeliacChipMarksLoggedFoodsAndExplainsWhy()
    }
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
        keep("1-settings-chips", app)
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
        for label in ["No gluten expected", "Contains gluten", "May contain gluten"] {
            XCTAssertTrue(rows.matching(NSPredicate(format: "label ENDSWITH %@", ", " + label)).firstMatch.waitForExistence(timeout: 20), "The card marks a food: \(label)")
        }

        keep("2-coach-card", app)

        app.tabBars.buttons["Diary"].tap()
        let meal = app.buttons["historyMeal"].firstMatch
        XCTAssertTrue(meal.waitForExistence(timeout: 10)); meal.tap()
        let marks = app.buttons.matching(identifier: "foodCheckMark")
        XCTAssertTrue(marks.firstMatch.waitForExistence(timeout: 10))
        keep("3-meal-details", app)
        let gluten = marks.matching(NSPredicate(format: "label == %@", "Contains gluten")).firstMatch
        XCTAssertGreaterThanOrEqual(gluten.frame.height, 44)
        gluten.tap()
        XCTAssertTrue(app.staticTexts["Bread is usually made with wheat."].waitForExistence(timeout: 5))
        keep("4-reason-sheet", app)
        app.buttons["foodCheckSet-none"].tap()
        XCTAssertTrue(gluten.waitForNonExistence(timeout: 10), "The mark changes at once, with no chat")

        app.navigationBars.buttons.firstMatch.tap()
        app.tabBars.buttons["Progress"].tap()
        let exposure = app.buttons["progressExposure-gluten"]
        XCTAssertTrue(exposure.waitForExistence(timeout: 10))
        for _ in 0..<6 where !exposure.isHittable { app.swipeUp() }
        XCTAssertTrue(exposure.label.contains("Days: 1"), exposure.label)
        keep("6-progress-row", app)
        exposure.tap()
        XCTAssertTrue(app.staticTexts["Salad"].waitForExistence(timeout: 5), "The day lists the food still marked")
        XCTAssertFalse(app.staticTexts["Bread"].exists, "A food marked as no gluten by hand is not an exposure")
        keep("7-exposure-list", app)
        app.navigationBars.buttons.firstMatch.tap()
        app.tabBars.buttons["Diary"].tap()
        XCTAssertTrue(meal.waitForExistence(timeout: 10)); meal.tap()
        let own = marks.matching(NSPredicate(format: "label == %@", "No gluten expected")).element(boundBy: 1)
        XCTAssertTrue(own.waitForExistence(timeout: 5)); own.tap()
        XCTAssertTrue(app.staticTexts["You marked this yourself."].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["foodCheckSet-none"].isSelected)
        keep("4b-marked-by-hand", app)
        app.buttons["foodCheckTellPip"].tap()
        XCTAssertTrue(app.buttons["coachReplyCancel"].waitForExistence(timeout: 10), "Coach opens quoting the food to correct")
        keep("5-tell-pip", app)

    }
}
