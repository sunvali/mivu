import XCTest

/// Pip's letter about last week, pinned by `--pip-letter-fixture`; the rules that write it are unit tested.
final class WeeklyLetterUITests: XCTestCase {
    private let logged = "You logged 6 of 7 days, and 5 of them landed near your calorie target."

    override func setUp() { continueAfterFailure = false }

    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--pip-letter-fixture", "--proof-english"] + arguments
        app.launch()
        return app
    }
    private func assertLetterSheet(in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(app.navigationBars["Pip’s letter"].waitForExistence(timeout: 5), file: file, line: line)
        let text = app.descendants(matching: .any)["pipLetterText"].firstMatch
        XCTAssertTrue(text.waitForExistence(timeout: 5), file: file, line: line)
        for sentence in [logged, "The food you logged most was", "Synthetic Greek yogurt", "in 4 meals.", "Protein was up from the week before.",
                         "Your average weight is down 0.4 kg from the week before.", "One idea for this week: add a little protein to breakfast."] {
            XCTAssertTrue(text.label.contains(sentence), "\(text.label) lacks \(sentence)", file: file, line: line)
        }
        let share = app.descendants(matching: .any)["sharePipLetter"].firstMatch
        XCTAssertTrue(share.waitForExistence(timeout: 5), "The picture is ready to share", file: file, line: line)
        XCTAssertGreaterThanOrEqual(share.frame.height, 44, file: file, line: line)
    }

    /// A tab by name: the Duo's sideways rail is not a tab bar.
    private func tab(_ name: String, in app: XCUIApplication) -> XCUIElement {
        let inBar = app.tabBars.buttons[name]
        return inBar.exists ? inBar : app.buttons.matching(NSPredicate(format: "label == %@", name)).firstMatch
    }

    func testLetterCardOnProgressOpensOnceThenWaitsUnderMore() {
        // The progress fixture gives the diary a running day; the pinned letter stands in for the one its 90 days would write.
        let app = launch(["--diary-progress-fixture"])
        XCTAssertTrue(app.buttons["Profile and settings"].waitForExistence(timeout: 15))
        tab("Progress", in: app).tap()
        let card = app.buttons["pipLetter"]
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertTrue(card.label.contains("Pip wrote you a letter"))
        XCTAssertGreaterThanOrEqual(card.frame.height, 44)
        XCTAssertLessThan(card.frame.minY, app.descendants(matching: .any)["progressRange"].firstMatch.frame.minY, "The letter leads the screen")
        card.tap()
        assertLetterSheet(in: app)
        app.buttons["Done"].tap()

        XCTAssertFalse(card.waitForExistence(timeout: 2), "An opened letter leaves the top of Progress")
        let row = app.buttons["progressPipLetter"]
        for _ in 0..<6 where !(row.exists && row.isHittable) { app.swipeUp() }
        XCTAssertTrue(row.isHittable, "and waits under More")
        row.tap()
        assertLetterSheet(in: app)
    }

    /// Yesterday has a lunch and today is empty, so the morning card shows; the app opens on Coach.
    func testMorningCardCarriesTheLetterUntilItIsOpened() {
        let app = launch(["--coach-ui-test", "--quick-prompts-fixture", "--quick-prompts-hour", "9", "--pip-notice-fixture"])
        XCTAssertTrue(app.navigationBars["Coach"].waitForExistence(timeout: 15))
        tab("Today", in: app).tap()
        let row = app.buttons["pipLetter"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["morningPipNotice"].exists, "The card holds one thing from Pip")
        row.tap()
        assertLetterSheet(in: app)
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["morningPipNotice"].waitForExistence(timeout: 5), "Once read, the day's notice takes its place back")
        XCTAssertFalse(row.exists)
    }
}
