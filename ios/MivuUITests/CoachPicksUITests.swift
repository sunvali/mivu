import XCTest

@MainActor final class CoachPicksUITests: XCTestCase {
    private func launch(_ extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-inference-fixture", "--proof-english"] + extra
        app.launch()
        XCTAssertTrue(app.navigationBars["Coach"].waitForExistence(timeout: 15))
        return app
    }
    private func cards(in app: XCUIApplication) -> XCUIElementQuery { app.descendants(matching: .any).matching(identifier: "coachPick") }
    private func receipts(in app: XCUIApplication) -> XCUIElementQuery { app.descendants(matching: .any).matching(identifier: "coachReceiptQuantity") }

    func testPicksAreEstimatesAndIHadThisLogsOne() {
        let app = launch()
        let input = app.textFields["coachInput"]; XCTAssertTrue(input.waitForExistence(timeout: 5))
        input.tap(); input.typeText("What should I order?"); app.buttons["coachSend"].tap()
        let first = cards(in: app).firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 20))
        XCTAssertTrue(first.label.contains("Grilled chicken salad") && first.label.contains("About 420 calories"), first.label)
        XCTAssertTrue(app.staticTexts["Pip's picks"].exists && app.staticTexts["Estimates for a typical serving."].exists)
        XCTAssertEqual(receipts(in: app).count, 0, "Suggesting logs nothing")
        // The cards are history: they come back after a restart, and the latest ones can still be logged.
        app.terminate(); app.launch()
        let had = app.buttons.matching(identifier: "coachPickHad")
        XCTAssertTrue(had.firstMatch.waitForExistence(timeout: 15) && had.firstMatch.isEnabled)
        // A restart lands on the end of the exchange, which can leave the first card under the header (the open Duo).
        for _ in 0..<3 where !had.firstMatch.isHittable { app.tables["coachViewport"].swipeDown() }
        XCTAssertGreaterThanOrEqual(had.firstMatch.frame.height.rounded(), 44)
        had.firstMatch.tap()
        let receipt = receipts(in: app).firstMatch
        XCTAssertTrue(receipt.waitForExistence(timeout: 20), "The picked dish is logged")
        XCTAssertTrue(receipt.label.contains("Grilled chicken salad") && receipt.label.contains("420"), receipt.label)
        XCTAssertEqual(had.count, 0, "The button leaves once a newer exchange arrives")
    }

    /// Picks from before the chip carry no marks, so the line that says to ask the kitchen must appear with it.
    func testTurningOnCeliacWarnsUnderPicksAlreadyOnScreen() {
        let app = launch()
        func tab(_ name: String) -> XCUIElement { app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch }
        /// On the Duo a sheet's bar scrolls away with the page.
        func tapInBar(_ button: XCUIElement) { for _ in 0..<6 where !(button.exists && button.isHittable) { app.swipeDown() }; button.tap() }
        let input = app.textFields["coachInput"]; XCTAssertTrue(input.waitForExistence(timeout: 5))
        input.tap(); input.typeText("What should I order?"); app.buttons["coachSend"].tap()
        XCTAssertTrue(cards(in: app).firstMatch.waitForExistence(timeout: 20))
        let kitchen = app.descendants(matching: .any)["coachPicksKitchen"].firstMatch
        XCTAssertFalse(kitchen.exists, "Nobody watches gluten yet")
        tab("Today").tap()
        app.buttons["profileSettings"].tap()
        let preferences = app.buttons["Diary preferences"]; XCTAssertTrue(app.buttons["doneSettings"].waitForExistence(timeout: 5))
        for _ in 0..<12 where !(preferences.exists && preferences.isHittable) { app.swipeUp(velocity: .slow) }
        preferences.tap()
        let celiac = app.buttons["dietChip-Celiac"]; XCTAssertTrue(celiac.waitForExistence(timeout: 5)); celiac.tap()
        let save = app.buttons["Save preferences"]
        for _ in 0..<4 where !save.isHittable { app.swipeUp() }
        save.tap()
        tapInBar(app.buttons["BackButton"].firstMatch); tapInBar(app.buttons["doneSettings"])
        tab("Coach").tap()
        XCTAssertTrue(kitchen.waitForExistence(timeout: 10))
    }

    func testOrderChipFillsTheQuestionAndOpensTheCamera() throws {
        let app = launch(["--quick-prompts-hour", "13"])
        let window = app.windows.firstMatch.frame
        // Two-chip rows (the Duo, short windows) keep only the logging chips, as before this feature.
        try XCTSkipIf(window.height < 700 || window.width > 600, "No advice chip in a two-chip row")
        let chip = app.buttons["coachQuickPrompt-ask.order"]
        XCTAssertTrue(chip.waitForExistence(timeout: 5))
        let row = app.descendants(matching: .any)["coachQuickPrompts"].firstMatch
        for _ in 0..<3 where !chip.isHittable { row.swipeLeft() }
        XCTAssertGreaterThanOrEqual(chip.frame.height.rounded(), 44)
        chip.tap()
        XCTAssertTrue(app.buttons["coachCameraShutter"].waitForExistence(timeout: 5), "The chip opens the camera")
        XCTAssertTrue(app.buttons["syntheticPhoto"].waitForExistence(timeout: 5)); app.buttons["syntheticPhoto"].tap()
        // Upright, one photo closes the camera by itself; the table pose keeps it open until Done.
        if !app.textFields["coachInput"].waitForExistence(timeout: 3) { app.buttons["coachCameraDone"].tap() }
        XCTAssertTrue(app.buttons["Remove photo 1"].waitForExistence(timeout: 5), "The menu photo waits in the draft")
        XCTAssertEqual(app.textFields["coachInput"].value as? String, "What should I order?")
        XCTAssertEqual(cards(in: app).count, 0, "Nothing is sent until the person taps Send")
        app.buttons["coachSend"].tap()
        XCTAssertTrue(cards(in: app).firstMatch.waitForExistence(timeout: 20), "The menu photo and question get Pip's picks")
    }
}
