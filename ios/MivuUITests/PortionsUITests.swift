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

    /// A short scroll: lifts the first food row clear of the floating Ask Pip button without pushing it under the header.
    private func nudgeUp(_ app: XCUIApplication) {
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)), to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
        from.press(forDuration: 0.1, thenDragTo: to)
    }
    /// Scrolls until the element sits clear of the floating buttons at the bottom and of the header: rows start at different
    /// heights on the iPhone, on the Duo and at large text, and a row under a floating button still reports itself hittable.
    private func bringIntoView(_ element: XCUIElement, in app: XCUIApplication) {
        let floor = app.frame.maxY - 260, ceiling = app.frame.minY + 170
        for _ in 0..<10 {
            if element.exists, element.frame.midY < floor, element.frame.midY > ceiling { return }
            if element.exists, element.frame.midY <= ceiling { app.swipeDown(velocity: .slow) } else { nudgeUp(app) }
        }
    }
    /// Opens the first meal on Today.
    private func openMeal(_ app: XCUIApplication) {
        let meal = app.buttons["mealRow"].firstMatch
        bringIntoView(meal, in: app)
        meal.tap()
    }

    /// A tab by name: the Duo's sideways rail is not a tab bar.
    private func tab(_ name: String, in app: XCUIApplication) -> XCUIElement {
        let inBar = app.tabBars.buttons[name]
        return inBar.exists ? inBar : app.buttons.matching(NSPredicate(format: "label == %@", name)).firstMatch
    }

    /// Form headers are drawn in capitals.
    private func header(_ app: XCUIApplication, _ title: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] %@", title)).firstMatch
    }

    func testTodayCountsPortionsAndFlipsToGrams() {
        let id = UUID().uuidString
        var app = launch(id)
        let control = app.buttons["portionSwitch-grams"]
        XCTAssertTrue(control.waitForExistence(timeout: 10))
        XCTAssertGreaterThanOrEqual(control.frame.height.rounded(), 44, "The switch is a full-size target")
        XCTAssertTrue(app.buttons["portionSwitch-portions"].isSelected && !control.isSelected)
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").exists)
        XCTAssertTrue(labelled(app, "Carb portions, 1 of 6, 5 left").exists)
        XCTAssertTrue(labelled(app, "Fat portions, 0 of 3, 3 left").exists)
        keep("1-today-portions", app)

        control.tap()
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["17 g"].exists, "Grams shows the exact protein the day holds")
        keep("2-today-grams", app)

        app.terminate()
        app = launch(id)
        XCTAssertTrue(app.buttons["portionSwitch-grams"].waitForExistence(timeout: 10))
        XCTAssertFalse(labelled(app, "Protein portions, 1 of 5, 4 left").exists, "The choice is remembered")
        app.buttons["portionSwitch-portions"].tap()
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").waitForExistence(timeout: 5))

        let row = app.buttons["mealRow"].firstMatch
        bringIntoView(row, in: app)
        XCTAssertTrue(row.label.contains("1 protein · 1 carb"), "The meal row says what the meal cost")
        row.tap()
        let pills = app.descendants(matching: .any).matching(identifier: "portionPill")
        for cost in ["1 protein", "1 carb", "Free"] {
            let pill = pills.matching(NSPredicate(format: "label == %@", cost)).firstMatch
            XCTAssertTrue(pill.waitForExistence(timeout: 5) || { bringIntoView(pill, in: app); return pill.exists }(), "A food shows what it cost: \(cost)")
        }
        keep("3-meal-portions", app)
    }

    func testCountsAsCorrectsAFoodByHand() {
        let app = launch()
        XCTAssertTrue(app.buttons["portionSwitch-grams"].waitForExistence(timeout: 10))
        openMeal(app)
        let eggs = app.buttons.matching(identifier: "editItem").matching(NSPredicate(format: "label CONTAINS %@", "Synthetic eggs")).firstMatch
        XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 10)); bringIntoView(eggs, in: app); eggs.tap()
        XCTAssertTrue(header(app, "Amount eaten").waitForExistence(timeout: 5), "Portion means one thing in the app")
        let protein = app.buttons["countsAs-protein"], fat = app.buttons["countsAs-fat"], free = app.buttons["countsAs-free"]
        XCTAssertTrue(protein.waitForExistence(timeout: 5))
        XCTAssertTrue(protein.isSelected && !fat.isSelected && !free.isSelected)
        XCTAssertGreaterThanOrEqual(protein.frame.height.rounded(), 44)
        let result = app.descendants(matching: .any)["foodCountsFor"]
        XCTAssertEqual(result.value as? String, "1 protein")
        free.tap()
        XCTAssertTrue(free.isSelected && !protein.isSelected)
        XCTAssertEqual(result.value as? String, "Free")
        protein.tap(); fat.tap()
        XCTAssertTrue(protein.isSelected && fat.isSelected && !free.isSelected)
        XCTAssertEqual(result.value as? String, "1 protein · 2 fat")
        keep("4-counts-as", app)
        app.buttons["saveItem"].tap()
        let pills = app.descendants(matching: .any).matching(identifier: "portionPill")
        XCTAssertTrue(pills.matching(NSPredicate(format: "label == %@", "1 protein, 2 fat")).firstMatch.waitForExistence(timeout: 10), "The saved count shows on the meal")
    }

    private func openGoals(_ app: XCUIApplication) {
        app.buttons["profileSettings"].tap()
        XCTAssertTrue(app.buttons["doneSettings"].waitForExistence(timeout: 10))
        // Settings is a lazy list: the row exists only once it is scrolled near.
        let goals = app.buttons["editGoals"]
        for _ in 0..<6 where !(goals.exists && goals.isHittable) { app.swipeUp() }
        goals.tap()
        XCTAssertTrue(app.buttons["trackingKind-portions"].waitForExistence(timeout: 10))
        // The rows unlock once the saved goal has loaded.
        let loaded = expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: app.buttons["trackingKind-portions"])
        wait(for: [loaded], timeout: 10)
    }

    func testChoosingPortionsInGoalsCountsOnTodayAndSendsThePlanToPip() {
        let app = launch(UUID().uuidString, ["--diary-progress-fixture"])
        openGoals(app)
        let portions = app.buttons["trackingKind-portions"], calories = app.buttons["trackingKind-calories"]
        XCTAssertTrue(calories.isSelected && !portions.isSelected)
        XCTAssertFalse(app.textFields["goalPortions-protein"].exists)
        portions.tap()
        XCTAssertTrue(portions.isSelected && !calories.isSelected)
        // The fixture's goal in effect is 2,100 kcal: 12 carb (960 kcal), 6 protein (840) and 7 fat (315) add up to it.
        keep("5-goals-portions", app)
        func field(_ id: String) -> String? {
            let field = app.textFields[id]
            for _ in 0..<8 where !field.exists { nudgeUp(app) }
            return field.value as? String
        }
        XCTAssertEqual(field("goalKcal"), "2100.0", "Turning portions on keeps the calorie goal")
        XCTAssertEqual(field("goalPortions-protein"), "6")
        XCTAssertEqual(field("goalPortions-carb"), "12")
        XCTAssertEqual(field("goalPortions-fat"), "7")
        XCTAssertFalse(app.textFields["goalCarbs"].exists, "Gram fields are hidden, not cleared")
        let size = app.textFields["goalPortionSize-protein"]
        for _ in 0..<8 where !(size.exists && size.isHittable) { nudgeUp(app) }
        XCTAssertEqual(size.value as? String, "13")
        keep("6-goals-sizes", app)
        // On the Duo the sheet's Cancel and Save bar scrolls away with the form.
        for _ in 0..<8 where !app.buttons["saveGoals"].exists { app.swipeDown() }
        app.buttons["saveGoals"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 10))
        for _ in 0..<8 where !app.buttons["doneSettings"].exists { app.swipeDown() }
        app.buttons["doneSettings"].tap()
        XCTAssertTrue(app.buttons["portionSwitch-grams"].waitForExistence(timeout: 10), "Today counts in portions after the save")
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "Protein portions, ", " of 6, ")).firstMatch.exists)

        openGoals(app)
        XCTAssertTrue(app.buttons["trackingKind-portions"].isSelected, "The choice is saved")
        let send = app.buttons["sendPlanToPip"]
        for _ in 0..<8 where !(send.exists && send.isHittable) { app.swipeUp() }
        send.tap()
        let input = app.textFields["coachInput"]
        XCTAssertTrue(input.waitForExistence(timeout: 20), "Settings closes and Coach opens")
        XCTAssertEqual(input.value as? String, "Here is the plan from my dietitian:")
    }

    /// The portion screens in dark mode, Hebrew and a large text size, kept for design review. Lookups are by identifier, so they hold in any language.
    func testPortionScreensOpenInDarkHebrewAndLargeText() {
        defer { XCUIDevice.shared.appearance = .light }
        let looks: [(name: String, dark: Bool, arguments: [String])] = [
            ("dark", true, ["--proof-english"]),
            ("hebrew", false, ["-AppleLanguages", "(he)", "-AppleLocale", "he_IL"]),
            ("large", false, ["--proof-english", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        ]
        for look in looks {
            XCUIDevice.shared.appearance = look.dark ? .dark : .light
            let app = XCUIApplication()
            app.launchArguments = ["--diary-ui-test", UUID().uuidString, "--portions-fixture"] + look.arguments
            app.launch()
            XCTAssertTrue(app.buttons["logMeal"].waitForExistence(timeout: 20), look.name)
            XCTAssertTrue(app.buttons["portionSwitch-grams"].waitForExistence(timeout: 10), look.name)
            XCTAssertTrue(app.descendants(matching: .any)["portionTiles"].exists, look.name)
            keep(look.name + "-1-today", app)
            let meal = app.buttons["mealRow"].firstMatch
            // The row starts under the Snap It and Log meal buttons, where it still reports itself hittable; at large text it starts further down.
            bringIntoView(meal, in: app)
            keep(look.name + "-2-today-meals", app)
            meal.tap()
            let food = app.buttons["editItem"].firstMatch
            XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 10), look.name)
            sleep(1); keep(look.name + "-3-meal", app)
            // At large text the foods start below the fold of a lazy list.
            bringIntoView(food, in: app)
            XCTAssertTrue(food.exists, look.name)
            keep(look.name + "-4-meal-foods", app)
            food.tap()
            XCTAssertTrue(app.buttons["countsAs-protein"].waitForExistence(timeout: 10), look.name)
            keep(look.name + "-5-edit-food", app)
            app.terminate()

            let goals = XCUIApplication()
            goals.launchArguments = ["--diary-ui-test", UUID().uuidString, "--portions-fixture"] + look.arguments
            goals.launch()
            XCTAssertTrue(goals.buttons["logMeal"].waitForExistence(timeout: 20), look.name)
            goals.buttons["profileSettings"].tap()
            let row = goals.buttons["editGoals"]
            XCTAssertTrue(goals.buttons["doneSettings"].waitForExistence(timeout: 10), look.name)
            for _ in 0..<8 where !(row.exists && row.isHittable) { goals.swipeUp() }
            row.tap()
            XCTAssertTrue(goals.buttons["trackingKind-portions"].waitForExistence(timeout: 10), look.name)
            sleep(1); keep(look.name + "-6-goals", goals)
            goals.swipeUp(); keep(look.name + "-7-goals-sizes", goals)
            goals.terminate()
        }
    }

    /// Coach with the fixture model, which groups its three foods the way a real reply would under a portions goal.
    func testLoggingInCoachShowsWhatTheMealCostAndTodayFollows() {
        let app = launch(UUID().uuidString, ["--portions-fixture", "--coach-ui-test", "--coach-navigation-start-today", "--coach-inference-fixture"])
        XCTAssertTrue(labelled(app, "Protein portions, 1 of 5, 4 left").waitForExistence(timeout: 10))
        tab("Coach", in: app).tap()
        let input = app.textFields["coachInput"]; XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap(); input.typeText("Synthetic meal"); app.buttons["coachSend"].tap()
        let rows = app.descendants(matching: .any).matching(identifier: "coachReceiptQuantity")
        // Eggs hold 12 g of protein (1 portion of 13 g), three slices of bread 45 g of carbs (3 portions), and salad is free.
        for (food, cost) in [("Eggs", "1 protein"), ("Bread", "3 carb"), ("Salad", "Free")] {
            XCTAssertTrue(rows.matching(NSPredicate(format: "label BEGINSWITH %@ AND label ENDSWITH %@", food, ", " + cost)).firstMatch.waitForExistence(timeout: 20), "The card says what \(food) cost: \(cost)")
        }
        keep("7-coach-card", app)
        tab("Today", in: app).tap()
        XCTAssertTrue(labelled(app, "Protein portions, 2 of 5, 3 left").waitForExistence(timeout: 10), "Today adds the new meal")
        XCTAssertTrue(labelled(app, "Carb portions, 4 of 6, 2 left").exists)
        XCTAssertTrue(labelled(app, "Fat portions, 0 of 3, 3 left").exists)
    }

    func testAPersonWithoutAPlanSeesNoSwitch() {
        let app = launch(UUID().uuidString, ["--diary-progress-fixture"])
        XCTAssertFalse(app.buttons["portionSwitch-grams"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["portionTiles"].exists)
        openMeal(app)
        let food = app.buttons["editItem"].firstMatch
        XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 10)); bringIntoView(food, in: app); food.tap()
        XCTAssertTrue(header(app, "Amount eaten").waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["countsAs-protein"].exists, "No portion controls without a portions plan")
    }
}
