# Portions tracking

Plan: [2026-11-30-portions-tracking.md](../superpowers/plans/2026-11-30-portions-tracking.md).
Spec: [2026-11-30-portions-tracking-design.md](../superpowers/specs/2026-11-30-portions-tracking-design.md).
Branch `feat/portions-tracking`, from `main` at `3e792dc4`.

## What changed

- A person can track protein, carbs and fat in dietitian-style **portions**
  instead of grams. Calories stay. It is chosen in onboarding ("Track in
  portions"), in Settings > Goals ("How you track"), or by telling Pip.
- The dated goal carries an optional plan: its kind, a daily budget per
  group and the grams in one portion (15 g carbs, 13 g protein, 5 g fat by
  default; 0.1 to 1000 g). Switching off keeps the budget and sizes.
- Pip tags each logged food with the groups it counts in. The app divides
  the food's grams by the sizes. A food with no groups counts from its
  grams.
- Today shows a Portions | Grams switch and three tiles; meal rows, the
  meal screen and Coach cards show what each food cost. Only a person whose
  goal is set to portions sees any of it.
- The food editor has a "Counts as" section. Its first header changed from
  "Portion" to "Amount eaten" for everyone.
- "Send my dietitian's plan to Pip" (Goals) and "I have a plan from my
  dietitian" (onboarding) save, then open Coach with an unsent message. Pip
  is told to read a plan, say what it read, and save only after a yes.
- The suggested budget follows the calorie goal (45% of energy from carb
  portions, 40% protein, 15% fat). This replaced the first design, which
  divided gram targets by portion sizes and suggested about 2,200 kcal of
  food for a 1,540 kcal goal.

## Evidence

Source `e8f92fc515735e307278be9ec9e946d56c5f6a80`. Xcode 27.2 (27B52), macOS
27.0.1. Regular iPhone: iOS 27.0 simulator "Mivu portions" (iPhone 17 Pro).
Duo: iOS 27.1 simulator "Mivu portions Duo" (iPhone Duo). Plain `xcodebuild
test -project ios/Mivu.xcodeproj -scheme Mivu -testPlan Mivu
-only-testing:... SWIFT_VERSION=6.0`; XcodeBuildMCP was not offered in this
session. The Mac was on US Eastern time.

| Run | Device | Result |
| --- | --- | --- |
| PortionsTests, ProgressEditorStateTests, OnboardingTargetsTests, CoachManualEngineTests, CoachReceiptPresentationTests, FoodChecksTests, CoachToolsFixtureTests | iPhone | 111 tests in 7 suites, all passed |
| PortionsUITests (6), DiaryUITests `testSetupTracksInPortionsAndHandsThePlanToPip` and `testFirstRunOpensSetupWithoutInventingRecords`, FoodCheckUITests (2) | iPhone | 10 of 10 passed |
| DiaryAmountEditorUITests (existing food editor, after the header rename) | iPhone | 11 of 11 passed, at `0e89c4ab` |
| PortionsUITests | Duo | 5 of 6 passed at `4b0794ac`; the sixth (`testLoggingInCoachShowsWhatTheMealCostAndTodayFollows`) failed in the test's own tab lookup and passed alone at `e8f92fc5` after that lookup was fixed |
| `python3 scripts/ci/languages.py check` | | passed |

The whole `MivuTests` and `MivuUITests` plans were not run. `CoachEngineTests`,
`CoachReplyLinesTests` and `CoachStoreTests` were run once mid-branch and
showed 7, 3 and 2 failing tests, the same counts recorded for `main` on this
Mac's time zone on 2026-11-25; they were not compared against `main` again.

Named tests for the behaviour:

- The calculation: `groupedFoodCountsOnlyInItsGroups`,
  `foodWithoutGroupsCountsFromItsGrams`, `freeFoodCountsNothing`,
  `unknownGroupAndUnknownNutrientCountNothing`,
  `missingSizeCountsNothingInsteadOfDividingByZero`, `totalsAddBeforeRounding`,
  `portionsShowToTheNearestHalf`.
- Old data loads, and a newer build's plan reads as calories:
  `goalAndFoodSavedBeforePortionsStillDecode`, `planFromANewerBuildLoadsAsCalories`,
  `goalWithoutAPlanEncodesNoKey`.
- Bad values: `invalidPlansAndGroupsAreRejected`, `badGroupsNeverBlockLoggingTheFood`,
  `badPlansAreRejected`, `aTinyPortionSizeIsRejectedAndAHugeCountNeverCrashes`.
- Only a portions goal gets the rules, the `groups` field and the screens;
  the shared tool contract is unchanged: `toolsCarryGroupsOnlyForAPortionsGoal`,
  `onlyAPortionsGoalGetsPortionRules`, `onlyAPortionsGoalGetsPortionRulesAndGroups`,
  `onlyAGoalSetToPortionsShowsPortionsAndTheSwitch`, `testAPersonWithoutAPlanSeesNoSwitch`.
- The plan keeps gram targets, carries forward and comes back:
  `portionsPlanKeepsGramTargetsCarriesForwardAndReturns`,
  `portionsGoalRoundTripsAndACalorieEditKeepsThePlan`,
  `aNewDateKeepsABudgetThatWasSwitchedOffEarlier`,
  `aDateWithoutItsOwnGoalStartsFromThePortionsPlanInEffect`,
  `setupSavesAPortionsPlanBesideTheGramTargetsAndTheSwitchTurnsItOff`.
- The suggested budget: `suggestedBudgetAddsUpToTheCalorieGoal`,
  `withoutACalorieGoalTheBudgetDividesGramTargetsBySizes`,
  `choosingPortionsSuggestsABudgetOnlyTheFirstTime`.
- Pip reads what is left rather than calculating: `loggingUnderAPortionsPlanReturnsWhatIsLeft`.
- A plan photo is not a meal: `aPlanPhotoIsNeverLoggedAsAMeal`.
- Another day never uses today's plan: `anotherDaysMealOrCardNeverUsesTodaysPlan`.
- Fixing a count by hand: `chipsToggleGroupsAndFreeClearsThem`,
  `handEditSavesGroupsAndARenameOrAmountChangeKeepsThem`, `testCountsAsCorrectsAFoodByHand`.
- The journeys on screen: `testTodayCountsPortionsAndFlipsToGrams`,
  `testChoosingPortionsInGoalsCountsOnTodayAndSendsThePlanToPip`,
  `testLoggingInCoachShowsWhatTheMealCostAndTodayFollows`,
  `testSetupTracksInPortionsAndHandsThePlanToPip`,
  `testPortionScreensOpenInDarkHebrewAndLargeText`.

## Reviews

- **Code review** of the whole branch: no critical findings. Three important
  findings were fixed, each with a test that failed first: a new date in
  Goals dropped a budget kept while switched off; a meal or Coach card from
  another day used today's plan; a near-zero portion size trapped in the
  count display.
- **Design review** on simulator screenshots (iPhone light, dark, Hebrew and
  a large text size; Duo in one pose): two blocking findings fixed. The
  Portions | Grams switch was 31 points tall and did not grow with the
  text; it is now two 44-point buttons. On the onboarding targets step the
  page showed through the pinned buttons; they now have a backing, and the
  dietitian button sits inside the card.
- **QA**: automated tests above plus a hands-on walkthrough on 2026-12-08
  with `agent-device 0.21.41` on the exact iOS source (`e8f92fc515735e307278be9ec9e946d56c5f6a80`,
  unchanged in `ios/Mivu/` through merge with `origin/main`):
  - **iPhone (`Mivu portions`, iPhone 17 Pro, iOS 27.0):** walked through
    onboarding to Targets, turned on "Track in portions" (2,220 kcal, 6.5 P /
    12.5 C / 7.5 F portions, "I have a plan from my dietitian" inside the card,
    solid pinned footer), saved to Today, toggled Portions ↔ Grams, logged a
    manual meal (Chicken breast, 240 kcal / 39 g protein → `3 of 6½`, `3½ left`
    and `3 protein` on the meal row and meal screen), opened Edit food
    ("Amount eaten" header, "Counts as" chips), marked it `Free` and confirmed
    Today dropped back to `0 of 6½` while keeping `240 kcal`, opened Settings ›
    Goals (Portions selected, 13/15/5 g sizes), and tapped "Send my dietitian's
    plan to Pip" → opened Coach with `"Here is the plan from my dietitian:"`
    unsent.
  - **iPhone Duo (`Mivu portions Duo`, iPhone Duo, iOS 27.1), closed and
    open:**
    - **Closed (hinge 0°, 466×678 pt outer panel):** walked through onboarding
      Targets with "Track in portions" on (scrolls cleanly behind pinned
      footer), saved to Today, toggled Portions ↔ Grams, checked 3 portion
      tiles and Settings › Goals.
    - **Open (hinge 180°, 669×951 pt inner panel / 951×669 pt window):**
      verified Today two-column layout with Portions | Grams switch and 3
      tiles on the left and Meals on the right, toggled Portions ↔ Grams,
      opened Settings › Goals (all portions targets and 13/15/5 g sizes), and
      tapped "Send my dietitian's plan to Pip" → landed in the Coach split view
      with Today's Portions card on the left and Coach pre-filled with the
      unsent dietitian-plan draft on the right.

## Blocked or not checked

- **A real plan photo read by ChatGPT.** No account is connected on the
  simulators. The plan-reading flow rests on Pip's instructions, the
  fixture model and `aPlanPhotoIsNeverLoggedAsAMeal`.
- **Translations.** The 35 new strings in Hebrew, Spanish and Russian follow
  the glossaries and pass the language check; no native speaker has read
  them.

## Known follow-ups

- On the Duo the Goals sheet's Cancel and Save bar scrolls away with the
  form, and the form is longer in portions mode. The toolbar code was not
  changed here; it was not compared with `main`.
- Hebrew number fields in Goals align opposite their labels (the energy
  field did already).
- The Today card changes height between Portions and Grams.
- "Counts as" shows a doubled divider under the chips, and selected chips
  differ by fill only.
- `coachPortions` reads a day's foods with one query per meal.
- The plan confirmation is a chat question, not the card with buttons from
  mockup 6.
- Android: `ignoreUnknownKeys` lets an iOS backup with `plan` and `groups`
  import, but Android drops both when it writes the diary back. The Android
  port is not started.
