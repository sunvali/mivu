import XCTest

@MainActor final class DiaryUITests: XCTestCase {
    private func launchHistory() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-navigation-start-today", "--diary-history-fixture"]
        app.launch()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Diary"].tap()
        return app
    }

    func testLogWithPipOpensCoachAndAddManuallyOpensForm() {
        let app = launchHistory()
        app.tabBars.buttons["Today"].tap()
        app.buttons["logMeal"].tap()
        XCTAssertTrue(app.navigationBars["Coach"].waitForExistence(timeout: 5))
        app.tabBars.buttons["Today"].tap()
        XCTAssertTrue(app.buttons["addManually"].waitForExistence(timeout: 5))
        XCTAssertGreaterThanOrEqual(app.buttons["addManually"].frame.height, 44)
        // Pip leads; typing numbers is a quieter link under it.
        XCTAssertGreaterThanOrEqual(app.buttons["addManually"].frame.minY, app.buttons["logMeal"].frame.maxY)
        XCTAssertGreaterThan(app.buttons["logMeal"].frame.width, app.buttons["addManually"].frame.width)
        app.buttons["addManually"].tap()
        XCTAssertTrue(app.navigationBars["Enter nutrition"].waitForExistence(timeout: 5))
    }

    func testAddNoteOrPhotoQuotesMealInCoach() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate("2026-10-12"))
        let meal = app.buttons["historyMeal"].firstMatch
        XCTAssertTrue(meal.waitForExistence(timeout: 5)); meal.tap()
        XCTAssertFalse(app.buttons["halfPortion"].exists)
        let note = app.buttons["correctMeal"]
        XCTAssertTrue(note.waitForExistence(timeout: 5)); // The pinned Ask Pip bar covers the list bottom, so scroll the row above it.
        for _ in 0..<5 where note.frame.maxY > app.buttons["mealAskPip"].frame.minY { app.swipeUp() }
        note.tap()
        XCTAssertTrue(app.buttons["coachReplyCancel"].waitForExistence(timeout: 10), "Coach opens quoting the meal")
    }

    func testSelectingPillShowsThatDaysMeals() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate("2026-10-12"))
        XCTAssertEqual(app.selectedDiaryDate, "2026-10-12")
        XCTAssertTrue(app.buttons["historyMeal"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Monday, 12 October"].exists)
        XCTAssertTrue(app.buttons["diaryAskPip"].exists && app.buttons["diaryAddMenu"].isEnabled)
    }

    func testDayAddMenuLogsWithPipQuotingTheDay() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate("2026-10-12"))
        app.buttons["diaryAddMenu"].tap()
        let log = app.buttons["logWithPipForDay"]
        XCTAssertTrue(log.waitForExistence(timeout: 5)); log.tap()
        XCTAssertTrue(app.otherElements["coachReplyBar"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["coachTimelineError"].waitForExistence(timeout: 3), "Logging opens the latest messages, not a jump to the day")
    }

    func testCalendarJumpSelectsDate() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate("2026-10-12"))
        app.buttons["chooseDiaryDate"].tap()
        XCTAssertTrue(app.buttons["applyDiaryDate"].waitForExistence(timeout: 5))
        app.buttons["applyDiaryDate"].tap()
        XCTAssertEqual(app.selectedDiaryDate, "2026-10-12", "The calendar opens on the selected day and keeps it")
        XCTAssertTrue(app.buttons["historyMeal"].firstMatch.waitForExistence(timeout: 5))
    }

    func testEmptyDateShowsNothingLoggedAndOnlyAskPip() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate(XCUIApplication.diaryLabel(Date())))
        XCTAssertTrue(app.staticTexts["Nothing logged"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["diaryAddMenu"].isEnabled)
        XCTAssertTrue(app.buttons["diaryAskPip"].exists)
    }

    func testAskPipOnEmptyDatePrefillsCoach() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate(XCUIApplication.diaryLabel(Date())))
        app.buttons["diaryAskPip"].tap()
        let input = app.textFields["coachInput"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        let prefilled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value BEGINSWITH %@", "For "), object: input)
        XCTAssertEqual(XCTWaiter.wait(for: [prefilled], timeout: 10), .completed, "Coach draft was \(input.value ?? "nil")")
    }

    func testProfileSwitchResetsSelectedDay() {
        let app = launchHistory()
        XCTAssertTrue(app.selectDiaryDate("2026-10-12"))
        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["localProfiles"].tap()
        let create = app.buttons["Create local profile"]
        XCTAssertTrue(create.waitForExistence(timeout: 5)); create.tap()
        let name = app.alerts.textFields.firstMatch; XCTAssertTrue(name.waitForExistence(timeout: 5)); name.typeText("Synthetic second profile")
        app.alerts.buttons["Create"].tap()
        XCTAssertTrue(app.staticTexts["Synthetic second profile"].firstMatch.waitForExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["doneSettings"].tap()
        XCTAssertTrue(app.diaryPills.firstMatch.waitForExistence(timeout: 10))
        XCTAssertNotEqual(app.selectedDiaryDate, "2026-10-12")
        XCTAssertFalse(app.buttons["historyMeal"].firstMatch.exists)
    }

    func testNewDayShowsMorningCheckInThatNeverBlocksLogging() {
        let app = launch(["--diary-history-fixture", "--rollover-ui-test"])
        let card = app.descendants(matching: .any)["morningCheckIn"]
        XCTAssertTrue(card.waitForExistence(timeout: 10), "The fixture's old active day must roll over to a new day")
        XCTAssertTrue(app.buttons["logMeal"].isHittable)
        XCTAssertTrue(app.buttons["morningWeightSkip"].exists, "The weigh-in is optional")
        // Coach asks the same weigh-in, and the weight can go in a message instead.
        app.tabBars.buttons["Coach"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        app.buttons["morningTellCoach"].tap()
        XCTAssertEqual(app.descendants(matching: .any)["coachInput"].value as? String, "My weight this morning is ")
        XCTAssertFalse(card.exists, "The check-in steps aside while typing")
    }
    /// The visible box, from Pip's strip on its top edge to the camera at its bottom edge. The text
    /// field's own accessibility frame stays one line tall while the vertical field grows on screen.
    private func boxHeight(in app: XCUIApplication) -> CGFloat {
        app.buttons["coachPhotos"].frame.maxY - app.descendants(matching: .any)["coachCompanionStrip"].firstMatch.frame.maxY
    }
    /// typeText returns before the box re-lays out; give it up to a second to change height.
    private func boxHeightAfterTyping(in app: XCUIApplication, from previous: CGFloat) -> CGFloat {
        for _ in 0..<10 where boxHeight(in: app) == previous { usleep(100_000) }
        return boxHeight(in: app)
    }
    func testCoachMessageBoxGrowsLineByLineUpToFourThenScrolls() {
        let app = launch()
        app.tabBars.buttons["Coach"].tap()
        let input = app.descendants(matching: .any)["coachInput"]
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        let line = "Synthetic oatmeal with berries and "
        var heights = [boxHeight(in: app)]
        for _ in 0..<7 { input.typeText(line); heights.append(boxHeightAfterTyping(in: app, from: heights.last ?? 0)) }
        // Each new line makes the box taller until the fourth; after that the text scrolls inside it.
        let tallest = heights.max() ?? 0
        XCTAssertEqual(heights, heights.sorted(), "The box never shrinks while typing: \(heights)")
        XCTAssertEqual(Set(heights.map { Int($0.rounded()) }).count, 4, "It grows one line at a time to four lines: \(heights)")
        XCTAssertEqual(heights.last ?? 0, tallest, accuracy: 1)
    }
    func testRedoSetupFromSettingsKeepsKeyboardDone() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-navigation-start-today", "--proof-english"]
        app.launch()
        let settings = app.buttons["profileSettings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        // The Setup section sits below the fold, and the list builds rows only as they scroll in.
        let redo = app.buttons["redoOnboarding"]
        reveal(redo, in: app)
        redo.tap()
        let next = app.buttons["onboardingNext"]
        XCTAssertTrue(next.waitForExistence(timeout: 5))
        next.tap()
        if app.buttons["cm"].waitForExistence(timeout: 3) { app.buttons["cm"].tap() }
        let height = app.textFields["onboardingHeight"]
        XCTAssertTrue(height.waitForExistence(timeout: 5))
        height.tap()
        XCTAssertTrue(app.keyboards.element.waitForExistence(timeout: 5))
        // The number pad has no return key; without this bar the person cannot leave the field.
        let done = app.buttons["keyboardDone"]
        XCTAssertTrue(done.waitForExistence(timeout: 3) && done.isHittable)
        done.tap()
        XCTAssertTrue(next.waitForExistence(timeout: 3) && next.isHittable)
    }
    /// Answers every question with metric units, the 1990 birth year and Female, then leaves the targets screen open.
    private func answerSetup(in app: XCUIApplication) -> XCUIElement {
        let next = app.buttons["onboardingNext"]
        XCTAssertTrue(next.waitForExistence(timeout: 10))
        next.tap()
        XCTAssertTrue(app.buttons["cm"].waitForExistence(timeout: 5))
        app.buttons["cm"].tap()
        replace(app.textFields["onboardingHeight"], with: "170")
        app.buttons["keyboardDone"].tap()
        next.tap()
        app.buttons["kg"].tap()
        replace(app.textFields["onboardingWeight"], with: "80")
        app.buttons["keyboardDone"].tap()
        // Dragging the ruler left raises the weight in 0.1 kg steps; typing then sets it exactly again.
        app.descendants(matching: .any)["onboardingWeightRuler"].swipeLeft()
        let dragged = (app.textFields["onboardingWeight"].value as? String).flatMap(Double.init) ?? 0
        XCTAssertGreaterThan(dragged, 80)
        XCTAssertEqual(dragged * 10, (dragged * 10).rounded(), accuracy: 0.001)
        replace(app.textFields["onboardingWeight"], with: "80")
        app.buttons["keyboardDone"].tap()
        next.tap()
        let year = app.pickerWheels.element
        XCTAssertTrue(year.waitForExistence(timeout: 5))
        year.adjust(toPickerWheelValue: "1990")
        next.tap()
        // A sex card answers and moves on; there is no Continue on this screen.
        XCTAssertFalse(next.exists)
        app.buttons["onboardingSex-female"].tap()
        let target = app.textFields["onboardingTarget"]
        XCTAssertTrue(target.waitForExistence(timeout: 5))
        XCTAssertEqual(target.value as? String, "80", "The goal starts at the current weight")
        replace(target, with: "72")
        app.buttons["keyboardDone"].tap()
        XCTAssertTrue(app.staticTexts["8 kg to lose"].waitForExistence(timeout: 3))
        next.tap()
        XCTAssertTrue(app.buttons["onboardingActivity-some"].isSelected, "On my feet some is the default activity")
        XCTAssertTrue(app.buttons["onboardingPace-steady"].isSelected)
        next.tap() // activity and pace
        next.tap() // diet
        XCTAssertTrue(app.staticTexts["Estimate"].waitForExistence(timeout: 5))
        return next
    }
    func testFirstRunOpensSetupWithoutInventingRecords() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--onboarding-ui-test", "--proof-english"]
        app.launch()
        // No name to invent: the first diary is created and Pip's setup opens. Answer, keep the estimate, save it.
        let save = answerSetup(in: app)
        XCTAssertTrue(app.buttons["onboardingTune"].exists, "ChatGPT tuning is offered after the estimate, not before it")
        XCTAssertTrue(app.staticTexts["Requires ChatGPT Go or higher."].isHittable)
        save.tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.tabBars.buttons["Today"].isSelected)
        XCTAssertEqual(app.buttons.matching(identifier: "mealRow").count, 0)
        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.buttons["localProfiles"].label.contains("My diary"))
    }
    func testSetupTracksInPortionsAndHandsThePlanToPip() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--onboarding-ui-test", "--proof-english"]
        app.launch()
        _ = answerSetup(in: app)
        let toggle = app.switches["onboardingPortions"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        XCTAssertFalse(app.textFields["onboardingPortions-protein"].exists, "Off by default: the step shows grams as before")
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        let protein = app.textFields["onboardingPortions-protein"]
        XCTAssertTrue(protein.waitForExistence(timeout: 5))
        XCTAssertFalse((protein.value as? String ?? "").isEmpty, "The budget is suggested from the targets")
        let shot = XCTAttachment(screenshot: app.screenshot()); shot.name = "onboarding-portions"; shot.lifetime = .keepAlways; add(shot)
        let plan = app.buttons["onboardingDietitianPlan"]
        for _ in 0..<4 where !plan.isHittable { app.swipeUp() }
        plan.tap()
        // Setup saves and closes, and Coach holds the unsent message for the photo or text of the plan.
        let input = app.textFields["coachInput"]
        XCTAssertTrue(input.waitForExistence(timeout: 20))
        XCTAssertEqual(input.value as? String, "Here is the plan from my dietitian:")
        app.tabBars.buttons["Today"].tap()
        XCTAssertTrue(app.buttons["portionSwitch-grams"].waitForExistence(timeout: 10), "The saved goal counts in portions")
    }
    func testSetupExplainsPlanPermissionAfterSignIn() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--onboarding-ui-test", "--plan-permission-missing-fixture", "--proof-english"]
        app.launch()
        let save = answerSetup(in: app)
        XCTAssertTrue(app.staticTexts["You’re signed in. Allow Mivu to use your ChatGPT plan for analysis."].isHittable)
        XCTAssertEqual(app.buttons["onboardingTune"].label, "Enable ChatGPT plan usage")
        save.tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 10), "Setup still saves the local estimate")
    }
    func testSetupHidesTuneForAPlanThatCannotConnect() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--onboarding-ui-test", "--plan-not-eligible-fixture", "--proof-english"]
        app.launch()
        let save = answerSetup(in: app)
        XCTAssertFalse(app.buttons["onboardingTune"].exists, "Connect can never succeed for this account")
        XCTAssertTrue(app.buttons["onboardingUseAnotherAI"].exists, "Another AI can still tune the targets")
        save.tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 10), "Setup finishes without a ChatGPT connection")
    }
    func testSetupOffersAnotherAIBesideChatGPT() {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--onboarding-ui-test", "--proof-english"]
        app.launch()
        _ = answerSetup(in: app)
        // ChatGPT stays the main tune button; the key services sit behind one quiet link.
        let other = app.buttons["onboardingUseAnotherAI"]
        XCTAssertTrue(other.waitForExistence(timeout: 5))
        // The link sits in the page; on short screens it starts under the action bar, which isHittable does not see.
        let tune = app.buttons["onboardingTune"]
        for _ in 0..<4 where other.frame.maxY > tune.frame.minY - 40 { app.swipeUp() }
        XCTAssertLessThan(other.frame.maxY, tune.frame.minY - 40, "Scrolled clear of the action bar")
        XCTAssertEqual(app.buttons["onboardingTune"].label, "Tune with ChatGPT")
        let step = XCTAttachment(screenshot: app.screenshot()); step.name = "Setup results step"; step.lifetime = .keepAlways; add(step)
        other.tap()
        XCTAssertTrue(app.navigationBars["Use another AI"].waitForExistence(timeout: 5))
        for service in ["claude", "openAI", "gemini", "grok", "openRouter"] { XCTAssertTrue(app.buttons["keyService." + service].exists, service) }
        let list = XCTAttachment(screenshot: app.screenshot()); list.name = "Use another AI"; list.lifetime = .keepAlways; add(list)
        app.buttons["Cancel"].tap()
        XCTAssertTrue(other.waitForExistence(timeout: 5), "Cancelling returns to the targets with nothing chosen")
    }
    func testPrecisionGlassReferenceScreensInBothAppearances() {
        for mode in ["light", "dark"] {
            let app = launch(["--proof-" + mode])
            app.buttons["logMeal"].tap()
            let note = app.textFields["mealText"]
            XCTAssertTrue(note.waitForExistence(timeout: 5))
            note.tap(); note.typeText("Synthetic lunch")
            if app.buttons["doneMealText"].exists { app.buttons["doneMealText"].tap() }
            let capture = XCTAttachment(screenshot: app.screenshot())
            capture.name = "Precision Glass Capture " + mode; capture.lifetime = .keepAlways; add(capture)
            app.buttons["sendMeal"].tap()
            XCTAssertTrue(app.buttons["mealRow"].firstMatch.waitForExistence(timeout: 10))
            for tab in ["Today", "Diary", "Progress", "Coach"] {
                app.tabBars.buttons[tab].tap()
                XCTAssertTrue(app.buttons["profileSettings"].waitForExistence(timeout: 5))
                if tab == "Coach" {
                    let heading = app.staticTexts["What would you like to record?"]
                    XCTAssertTrue(heading.waitForExistence(timeout: 5))
                    XCTAssertGreaterThanOrEqual(heading.frame.minX, app.frame.minX + 16)
                    XCTAssertGreaterThanOrEqual(app.buttons["coachDate"].frame.minY, app.navigationBars["Coach"].frame.maxY)
                }
                let screen = XCTAttachment(screenshot: app.screenshot())
                screen.name = "Precision Glass " + tab + " " + mode; screen.lifetime = .keepAlways; add(screen)
            }
            app.buttons["profileSettings"].tap()
            XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
            let settings = XCTAttachment(screenshot: app.screenshot())
            settings.name = "Precision Glass Settings " + mode; settings.lifetime = .keepAlways; add(settings)
            app.terminate()
        }
    }

    func testPrecisionGlassNavigationAndSettingsReturn() {
        let app = launch()
        let expected = ["Today", "Diary", "Progress", "Coach"]
        XCTAssertEqual(app.tabBars.buttons.allElementsBoundByIndex.map(\.label), expected)
        for tab in expected {
            app.tabBars.buttons[tab].tap()
            let profile = app.buttons["profileSettings"]
            XCTAssertTrue(profile.waitForExistence(timeout: 5))
            profile.tap()
            XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
            app.buttons["doneSettings"].tap()
            XCTAssertTrue(app.tabBars.buttons[tab].isSelected)
        }
    }

    private func launch(_ extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--proof-english"] + extra
        app.launch()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 15))
        return app
    }
    private func reveal(_ element: XCUIElement, in app: XCUIApplication) {
        let lists = app.collectionViews.allElementsBoundByIndex + app.tables.allElementsBoundByIndex
        guard let list = lists.reversed().first(where: { list in
            list.isHittable || (list.buttons.allElementsBoundByIndex + list.textFields.allElementsBoundByIndex + list.staticTexts.allElementsBoundByIndex).contains(where: { $0.isHittable })
        }) else { XCTFail("The destination must contain a foreground native list"); return }
        for _ in 0..<10 where !readyToUse(element, in: app) {
            if element.exists, !element.frame.isEmpty,
               element.frame.midY < app.navigationBars.firstMatch.frame.maxY {
                list.swipeDown()
            } else {
                list.swipeUp()
            }
        }
        for _ in 0..<10 where !readyToUse(element, in: app) { list.swipeDown() }
        XCTAssertTrue(readyToUse(element, in: app), "The target must be reachable; rows must clear fixed controls")
    }
    private func readyToUse(_ element: XCUIElement, in app: XCUIApplication) -> Bool {
        guard element.exists, element.isHittable else { return false }
        // isHittable stays true under the pinned Log meal bar, so list rows must clear it.
        guard ["logWeight", "mealRow"].contains(element.identifier) else { return true }
        let top = app.navigationBars.firstMatch.frame.maxY
        var bottom = app.frame.maxY
        let tabs = app.tabBars.firstMatch
        if tabs.exists { bottom = min(bottom, tabs.frame.minY) }
        let keyboard = app.keyboards.firstMatch
        if keyboard.exists { bottom = min(bottom, keyboard.frame.minY) }
        let capture = app.buttons["logMeal"]
        if capture.exists, capture.isHittable { bottom = min(bottom, capture.frame.minY - 12) }
        let frame = element.frame
        guard bottom > top else { return false }
        guard frame.height <= bottom - top else { return true }
        return frame.minY >= top + 4 && frame.maxY <= bottom - 4
    }
    private func replace(_ field: XCUIElement, with value: String) {
        field.tap()
        // A centered tap can place the caret before a short, trailing-aligned value.
        field.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)).tap()
        if let text = field.value as? String, !text.isEmpty { field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: text.count)) }
        field.typeText(value)
        XCTAssertEqual(field.value as? String, value, "The edited amount must match the requested value before saving")
    }

    func testCapturePhotoReviewCorrectionEditingAndHistory() {
        let app = launch(["--proof-hebrew", "-AppleLanguages", "(he)", "-AppleLocale", "he_IL"])
        app.buttons["logMeal"].tap()
        let field = app.textFields["mealText"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertLessThan(app.navigationBars.buttons["Cancel"].frame.midX, app.buttons["sendMeal"].frame.midX)
        field.tap(); field.typeText("Synthetic lunch")
        if app.buttons["doneMealText"].exists { app.buttons["doneMealText"].tap() }
        app.buttons["syntheticPhoto"].tap()
        let review = app.switches["reviewFirst"]
        let toggle = review.switches.firstMatch
        reveal(toggle, in: app); toggle.tap()
        guard review.value as? String == "1" else {
            let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = "Review switch input failure"; attachment.lifetime = .keepAlways; add(attachment)
            print("REVIEW_SWITCH_INPUT_STATE\n" + review.debugDescription)
            XCTFail("Review switch must be on before sending"); return
        }
        app.buttons["sendMeal"].tap()
        let row = app.buttons["mealRow"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10)); reveal(row, in: app); row.tap()
        XCTAssertFalse(app.tabBars.buttons["Today"].isHittable, "Focused meal details must hide the tab bar")
        let accept = app.buttons["acceptReview"]
        reveal(accept, in: app); XCTAssertTrue(accept.waitForExistence(timeout: 10)); accept.tap()
        let edit = app.buttons["editItem"].firstMatch
        reveal(edit, in: app); edit.tap()
        let quantity = app.textFields["itemQuantity"]
        XCTAssertTrue(quantity.waitForExistence(timeout: 5))
        XCTAssertLessThan(app.navigationBars.buttons["Cancel"].frame.midX, app.buttons["saveItem"].frame.midX)
        let itemScreen = XCTAttachment(screenshot: app.screenshot()); itemScreen.name = "English item editor"; itemScreen.lifetime = .keepAlways; add(itemScreen)
        replace(quantity, with: "2")
        app.buttons["saveItem"].tap()
        let energy = app.staticTexts["190"]
        XCTAssertTrue(energy.waitForExistence(timeout: 10)); reveal(energy, in: app)
        app.navigationBars.buttons.firstMatch.tap()
        let weight = app.buttons["logWeight"]
        reveal(weight, in: app); weight.tap()
        let input = app.textFields["weightInput"]
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        XCTAssertLessThan(app.navigationBars.buttons["Cancel"].frame.midX, app.buttons["saveWeight"].frame.midX)
        let weightScreen = XCTAttachment(screenshot: app.screenshot()); weightScreen.name = "English weight sheet"; weightScreen.lifetime = .keepAlways; add(weightScreen)
        input.tap(); input.typeText("70")
        app.buttons["saveWeight"].tap()
        app.tabBars.buttons["Diary"].tap()
        XCTAssertTrue(app.navigationBars["Diary"].waitForExistence(timeout: 5))
        let savedWeight = app.staticTexts["Morning weight, 70 kg"]
        reveal(savedWeight, in: app); XCTAssertTrue(savedWeight.waitForExistence(timeout: 5))
        let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = "Synthetic diary history"; attachment.lifetime = .keepAlways; add(attachment)
    }

    func testCancelDoesNotCreateMealAndProfilesRemainSeparate() {
        let app = launch()
        app.buttons["logMeal"].tap()
        let text = app.textFields["mealText"]; XCTAssertTrue(text.waitForExistence(timeout: 5)); text.tap(); text.typeText("Unsaved synthetic input")
        app.navigationBars.buttons["Cancel"].tap()
        let keepEditing = app.buttons["Keep editing"]
        XCTAssertTrue(keepEditing.waitForExistence(timeout: 5)); keepEditing.tap()
        XCTAssertEqual(text.value as? String, "Unsaved synthetic input", "Keeping the editor must preserve the draft")
        app.navigationBars.buttons["Cancel"].tap()
        let discard = app.buttons["Discard changes"]
        XCTAssertTrue(discard.waitForExistence(timeout: 5)); discard.tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["mealRow"].firstMatch.exists)
        let settings = app.buttons["profileSettings"]
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == true AND hittable == true"), object: settings)
        guard XCTWaiter.wait(for: [ready], timeout: 5) == .completed else { XCTFail("Profile and settings must be reachable after composer dismissal"); return }
        settings.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["localProfiles"].tap()
        XCTAssertTrue(app.navigationBars["Local profiles"].waitForExistence(timeout: 5))
        let create = app.buttons["Create local profile"]
        XCTAssertTrue(create.waitForExistence(timeout: 5)); create.tap()
        let name = app.alerts.textFields.firstMatch; XCTAssertTrue(name.waitForExistence(timeout: 5)); name.typeText("Synthetic second profile")
        app.alerts.buttons["Create"].tap()
        XCTAssertTrue(app.staticTexts["Synthetic second profile"].firstMatch.waitForExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["doneSettings"].tap()
        app.tabBars.buttons["Today"].tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 5)); XCTAssertFalse(app.buttons["mealRow"].firstMatch.exists)
    }

    func testSwipeDeletesAnotherProfileAndKeepsTheSelectedOne() {
        let app = launch()
        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["localProfiles"].tap()
        XCTAssertTrue(app.navigationBars["Local profiles"].waitForExistence(timeout: 5))
        let create = app.buttons["Create local profile"]
        XCTAssertTrue(create.waitForExistence(timeout: 5)); create.tap()
        let name = app.alerts.textFields.firstMatch; XCTAssertTrue(name.waitForExistence(timeout: 5)); name.typeText("Synthetic removable")
        app.alerts.buttons["Create"].tap()
        let row = { (name: String) in app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch }
        let removable = row("Synthetic removable")
        XCTAssertTrue(removable.waitForExistence(timeout: 5))
        row("My diary").tap()
        XCTAssertTrue(app.staticTexts["My diary"].waitForExistence(timeout: 5), "Switching must select the kept profile first")
        removable.swipeLeft()
        let delete = app.buttons["Delete"]
        XCTAssertTrue(delete.waitForExistence(timeout: 5))
        let swipe = XCTAttachment(screenshot: app.screenshot()); swipe.name = "Profile swipe delete"; swipe.lifetime = .keepAlways; add(swipe)
        delete.tap()
        XCTAssertTrue(app.staticTexts["Delete Synthetic removable?"].waitForExistence(timeout: 5))
        let dialog = XCTAttachment(screenshot: app.screenshot()); dialog.name = "Profile delete confirmation"; dialog.lifetime = .keepAlways; add(dialog)
        app.buttons["Delete profile"].firstMatch.tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: removable)
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 5), .completed, "The swiped profile must leave the list")
        XCTAssertTrue(app.staticTexts["My diary"].exists, "The other profile must stay selected")
        XCTAssertTrue(row("My diary").exists)
    }

    func testUnsavedSettingsRequireExplicitDiscard() {
        let app = launch()
        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        let preferences = app.buttons["Diary preferences"]
        reveal(preferences, in: app); preferences.tap()
        XCTAssertTrue(app.navigationBars["Diary preferences"].waitForExistence(timeout: 5))

        let dietaryPreferences = app.textFields["dietaryPreferences"]
        XCTAssertTrue(dietaryPreferences.waitForExistence(timeout: 5))
        dietaryPreferences.tap()
        dietaryPreferences.typeText("Synthetic dietary preference")
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))

        app.buttons["doneSettings"].tap()
        let keepEditing = app.buttons["Keep editing"]
        XCTAssertTrue(keepEditing.waitForExistence(timeout: 5))
        keepEditing.tap()
        reveal(preferences, in: app); preferences.tap()
        let retainedDraft = app.textFields["dietaryPreferences"]
        XCTAssertTrue(retainedDraft.waitForExistence(timeout: 5))
        XCTAssertEqual(retainedDraft.value as? String, "Synthetic dietary preference")

        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        app.buttons["doneSettings"].tap()
        let discard = app.buttons["Discard changes"]
        XCTAssertTrue(discard.waitForExistence(timeout: 5))
        discard.tap()
        XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 5))

        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
        reveal(preferences, in: app); preferences.tap()
        let discardedDraft = app.textFields["dietaryPreferences"]
        XCTAssertTrue(discardedDraft.waitForExistence(timeout: 5))
        XCTAssertNotEqual(discardedDraft.value as? String, "Synthetic dietary preference")
    }

    private func capturePhotoOnlyReview(in app: XCUIApplication) -> XCUIElement {
        app.buttons["logMeal"].tap()
        XCTAssertTrue(app.buttons["syntheticPhoto"].waitForExistence(timeout: 5))
        app.buttons["syntheticPhoto"].tap()
        let review = app.switches["reviewFirst"]
        let toggle = review.switches.firstMatch; reveal(toggle, in: app); toggle.tap()
        XCTAssertEqual(review.value as? String, "1")
        app.buttons["sendMeal"].tap()
        let row = app.buttons["mealRow"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        return row
    }

    func testPhotoOnlyReviewHasReadableMealTitle() {
        let app = launch()
        let row = capturePhotoOnlyReview(in: app)
        let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = "Photo-only review meal title"; attachment.lifetime = .keepAlways; add(attachment)
        XCTAssertTrue(row.label.contains("Meal"), "Photo-only pending/review meals need a readable fallback title; actual label: " + row.label)
    }

    func testPinchZoomGrowsAroundTheFingers() {
        let app = launch()
        let row = capturePhotoOnlyReview(in: app)
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", "Awaiting review"), object: row)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 10), .completed)
        reveal(row, in: app); row.tap()
        let photo = app.buttons["viewMealPhoto"].firstMatch
        reveal(photo, in: app); photo.tap()
        let zoom = app.scrollViews["mealPhotoZoom"], image = app.images["Meal photo"]
        XCTAssertTrue(image.waitForExistence(timeout: 5))
        zoom.pinch(withScale: 2.5, velocity: 2)
        XCTAssertNotEqual(app.staticTexts["photoZoomLevel"].label, "100%")
        XCTAssertGreaterThan(image.frame.width, zoom.frame.width * 1.5)
        XCTAssertEqual(image.frame.midX, zoom.frame.midX, accuracy: 40, "A pinch in the middle keeps the middle in view")
        XCTAssertEqual(image.frame.midY, zoom.frame.midY, accuracy: 40)
    }

    func testMealPhotoViewerClosingAndCancelledDeletionPreserveRecord() {
        let app = launch()
        let row = capturePhotoOnlyReview(in: app)
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", "Awaiting review"), object: row)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 10), .completed)
        let originalLabel = row.label
        reveal(row, in: app); row.tap()
        let photo = app.buttons["viewMealPhoto"].firstMatch
        reveal(photo, in: app); photo.tap()
        XCTAssertTrue(app.navigationBars["Meal photo"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["Photo timing: Unspecified"].exists, "No timing line for a photo without one")
        app.buttons["zoomInPhoto"].tap()
        XCTAssertEqual(app.staticTexts["photoZoomLevel"].label, "200%")
        app.scrollViews["mealPhotoZoom"].doubleTap()
        XCTAssertEqual(app.staticTexts["photoZoomLevel"].label, "100%")
        app.buttons["deleteViewedPhoto"].tap()
        let cancel = app.buttons["Cancel"]
        XCTAssertTrue(cancel.waitForExistence(timeout: 5)); cancel.tap()
        XCTAssertTrue(app.buttons["closeMealPhoto"].isHittable)
        app.buttons["closeMealPhoto"].tap()
        XCTAssertTrue(app.navigationBars["Meal"].waitForExistence(timeout: 5))
        XCTAssertTrue(photo.exists, "Closing or cancelling deletion must preserve the attachment")
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.buttons["mealRow"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.buttons.matching(identifier: "mealRow").count, 1)
        XCTAssertEqual(app.buttons["mealRow"].firstMatch.label, originalLabel, "Viewing a photo must not change its meal")
    }

    func testLogMealFromSelectedHistoricalDayKeepsTodaySeparate() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--coach-ui-test", "--coach-inference-fixture", "--proof-english"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Coach"].waitForExistence(timeout: 15))
        let input = app.textFields["coachInput"]
        input.tap(); input.typeText("Yesterday I had dessert"); app.buttons["coachSend"].tap()
        let receipt = app.buttons["coachMealLink"].firstMatch
        XCTAssertTrue(receipt.waitForExistence(timeout: 15))
        app.tabBars.buttons["Today"].tap()
        let todayMeals = app.buttons.matching(identifier: "mealRow").count
        app.tabBars.buttons["Diary"].tap()
        XCTAssertTrue(app.diaryPills.firstMatch.waitForExistence(timeout: 10))
        let active = app.selectedDiaryDate
        // The dessert's day is the one recorded pill; after midnight it can be the active waking day itself.
        let dessertDay = app.diaryPills.matching(NSPredicate(format: "label CONTAINS %@", "1 meal")).firstMatch
        XCTAssertTrue(dessertDay.waitForExistence(timeout: 10))
        let date = try XCTUnwrap(dessertDay.value as? String)
        try XCTSkipIf(date == active, "Coach logged yesterday's dessert on the active waking day (run after midnight)")
        XCTAssertTrue(app.selectDiaryDate(date))
        let menu = app.buttons["diaryAddMenu"]
        XCTAssertTrue(menu.waitForExistence(timeout: 5)); menu.tap()
        let log = app.buttons["enterNutritionForDay"]
        XCTAssertTrue(log.waitForExistence(timeout: 5)); log.tap()
        let food = app.textFields["manualFoodName"]
        XCTAssertTrue(food.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", date)).firstMatch.exists, "The form must show its selected destination")
        food.tap(); food.typeText("Synthetic selected-day meal")
        let kcal = app.textFields["manualCalories"]
        reveal(kcal, in: app); kcal.tap(); kcal.typeText("10")
        if app.buttons["doneManualNutrition"].exists { app.buttons["doneManualNutrition"].tap() }
        app.buttons["saveManualNutrition"].tap()
        let meal = app.buttons["savedDayMealReceipt"]
        XCTAssertTrue(meal.waitForExistence(timeout: 10)); reveal(meal, in: app); meal.tap()
        XCTAssertTrue(app.staticTexts["Time unspecified"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", date)).firstMatch.exists)
        app.navigationBars.buttons.firstMatch.tap()
        app.tabBars.buttons["Today"].tap()
        XCTAssertEqual(app.buttons.matching(identifier: "mealRow").count, todayMeals, "Historical capture must not move records into Today")
    }

    func testEnglishDarkLargeTextRendering() {
        let app = launch(["--proof-hebrew", "--proof-dark", "--proof-largest-text", "-AppleLanguages", "(he)", "-AppleLocale", "he_IL"])
        XCTAssertTrue(app.navigationBars["Today"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Apple sample mode"].exists)
        XCTAssertTrue(app.buttons["logMeal"].isHittable)
        let attachment = XCTAttachment(screenshot: app.screenshot()); attachment.name = "English dark largest accessibility5 Today"; attachment.lifetime = .keepAlways; add(attachment)
    }

    /// A Hebrew phone gets Hebrew, and the Language row hands the choice to iOS: Mivu has no picker of its own.
    func testHebrewPhoneLanguageRowOpensSystemSettings() {
        let app = launch(["-AppleLanguages", "(he)", "-AppleLocale", "he_IL"])
        XCTAssertTrue(app.buttons["profileSettings"].waitForExistence(timeout: 15))
        app.buttons["profileSettings"].tap()
        let preferences = app.buttons["diaryPreferences"]
        reveal(preferences, in: app); preferences.tap()
        let row = app.buttons["languageSettings"]
        reveal(row, in: app)
        XCTAssertTrue(row.isHittable)
        XCTAssertGreaterThanOrEqual(row.frame.height, 44)
        XCTAssertTrue(row.label.contains("עברית"), row.label)
        XCTAssertEqual(app.segmentedControls.count, 0, "Mivu has no language picker of its own")
        let capture = XCTAttachment(screenshot: app.screenshot()); capture.name = "Hebrew language row"; capture.lifetime = .keepAlways; add(capture)
        row.tap()
        XCTAssertTrue(XCUIApplication(bundleIdentifier: "com.apple.Preferences").wait(for: .runningForeground, timeout: 10))
    }
}
