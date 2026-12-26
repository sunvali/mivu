import XCTest

/// The seeded diary has three half-logged days and seven with nothing logged.
@MainActor final class DayReviewUITests: XCTestCase {
    private func launch(_ extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-inference-fixture", "--missed-days-fixture"] + (extra.contains("-AppleLanguages") ? [] : ["--proof-english"]) + extra
        app.launch()
        XCTAssertTrue(app.textFields["coachInput"].waitForExistence(timeout: 15))
        return app
    }
    private func send(_ text: String, in app: XCUIApplication) {
        let input = app.textFields["coachInput"]
        input.tap(); input.typeText(text); app.buttons["coachSend"].tap()
    }
    private func reveal(_ element: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<4 where !element.isHittable { app.tables["coachViewport"].swipeUp() }
    }

    func testListSkipsWhatIsTickedAndUndoBringsItBack() {
        let app = launch()
        send("Show me the days I only half logged", in: app)
        let rows = app.buttons.matching(identifier: "coachDayReviewRow"), skip = app.buttons["coachDayReviewSkip"]
        XCTAssertTrue(skip.waitForExistence(timeout: 20))
        XCTAssertEqual(rows.count, 4, "Three half-logged days and one row for the empty ones")
        XCTAssertEqual(skip.label, "Skip 10 days")
        XCTAssertTrue(rows.allElementsBoundByIndex.allSatisfy { $0.isSelected && $0.frame.height >= 44 })
        XCTAssertTrue(rows.element(boundBy: 3).label.hasPrefix("7 days with nothing logged"), rows.element(boundBy: 3).label)
        for _ in 0..<3 where !rows.element(boundBy: 0).isHittable { app.tables["coachViewport"].swipeDown() }
        rows.element(boundBy: 0).tap()
        XCTAssertFalse(rows.element(boundBy: 0).isSelected)
        XCTAssertEqual(skip.label, "Skip 9 days")
        reveal(skip, in: app); skip.tap()
        let done = app.staticTexts["coachDayReviewDone"]
        XCTAssertTrue(done.waitForExistence(timeout: 10)); XCTAssertEqual(done.label, "Skipped 9 days")
        // The card is history: it and its Undo come back after a restart.
        app.terminate(); app.launch()
        let undo = app.buttons["coachDayReviewUndo"]
        XCTAssertTrue(undo.waitForExistence(timeout: 15)); XCTAssertEqual(done.label, "Skipped 9 days")
        undo.tap()
        XCTAssertTrue(app.staticTexts["Undone. These days count again."].waitForExistence(timeout: 10))
        XCTAssertEqual(skip.label, "Skip 10 days")
    }

    /// The card swaps its buttons in place, so the second tap of a double tap must not reverse the first.
    func testDoubleTapOnUndoOnlyUndoes() {
        let app = launch()
        send("Detect missing or half days and make them ignored", in: app)
        let undo = app.buttons["coachDayReviewUndo"], done = app.staticTexts["coachDayReviewDone"]
        XCTAssertTrue(undo.waitForExistence(timeout: 20))
        let spot = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: undo.frame.midX, dy: undo.frame.midY))
        print("UNDO", undo.frame)
        spot.doubleTap()
        XCTAssertTrue(app.staticTexts["Undone. These days count again."].waitForExistence(timeout: 10))
        print("SKIP", app.buttons["coachDayReviewSkip"].frame, app.buttons.matching(identifier: "coachDayReviewRow").allElementsBoundByIndex.map { "\($0.frame) \($0.isSelected)" })
        XCTAssertFalse(done.waitForExistence(timeout: 2))
        XCTAssertEqual(app.buttons["coachDayReviewSkip"].label, "Skip 10 days")
        XCTAssertFalse(app.alerts.firstMatch.exists)
    }

    func testDetectAndIgnoreSkipsAtOnce() {
        let app = launch()
        send("Detect missing or half days and make them ignored", in: app)
        let done = app.staticTexts["coachDayReviewDone"]
        XCTAssertTrue(done.waitForExistence(timeout: 20)); XCTAssertEqual(done.label, "Skipped 10 days")
        XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "10 days no longer count in your averages")).firstMatch.exists)
        XCTAssertTrue(app.buttons["coachDayReviewUndo"].isHittable)
    }
}
