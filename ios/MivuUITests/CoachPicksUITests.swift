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
