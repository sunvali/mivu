import XCTest

@MainActor final class PortionsUITests: XCTestCase {
    /// Kept in the result bundle for design review.
    private func keep(_ name: String, _ app: XCUIApplication) {
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = name; shot.lifetime = .keepAlways; add(shot)
    }
    private func launch(_ id: String = UUID().uuidString, _ extra: [String] = ["--portions-fixture"]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", id, "--proof-english"] + extra
        app.launch()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 20))
        return app
    }
    private func labelled(_ app: XCUIApplication, _ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    func testTodayCountsPortionsAndFlipsToGrams() {
        let id = UUID().uuidString
        var app = launch(id)
        let control = app.segmentedControls["portionSwitch"]
        XCTAssertTrue(control.waitForExistence(timeout: 10))
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").exists)
        XCTAssertTrue(labelled(app, "Carb portions, 1 of 6, 5 left").exists)
        XCTAssertTrue(labelled(app, "Fat portions, 0 of 3, 3 left").exists)
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "1 protein · 1 carb")).firstMatch.exists, "The meal row says what the meal cost")
        keep("1-today-portions", app)

        control.buttons["Grams"].tap()
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["17 g"].exists, "Grams shows the exact protein the day holds")
        keep("2-today-grams", app)

        app.terminate()
        app = launch(id)
        XCTAssertTrue(app.segmentedControls["portionSwitch"].waitForExistence(timeout: 10))
        XCTAssertFalse(labelled(app, "Protein portions, 1 of 5, 4 left").exists, "The choice is remembered")
        app.segmentedControls["portionSwitch"].buttons["Portions"].tap()
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").waitForExistence(timeout: 5))

        // The row starts under the Snap It and Log meal buttons.
        app.swipeUp()
        app.buttons["mealRow"].firstMatch.tap()
        let pills = app.descendants(matching: .any).matching(identifier: "portionPill")
        XCTAssertTrue(pills.firstMatch.waitForExistence(timeout: 10))
        for cost in ["1 protein", "1 carb"] {
            XCTAssertTrue(pills.matching(NSPredicate(format: "label == %@", cost)).firstMatch.exists, "A food shows what it cost: \(cost)")
        }
        app.swipeUp()
        XCTAssertTrue(pills.matching(NSPredicate(format: "label == %@", "Free")).firstMatch.waitForExistence(timeout: 5), "A free food says so")
        keep("3-meal-portions", app)
    }

    func testAPersonWithoutAPlanSeesNoSwitch() {
        let app = launch(UUID().uuidString, ["--diary-progress-fixture"])
        XCTAssertFalse(app.segmentedControls["portionSwitch"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["portionTiles"].exists)
    }
}
