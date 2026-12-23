# Android portions tracking

Port of iOS #202. Product source `82b723ea04ab29534b6a8b584ae83f0b9a5086ed` (on `main` at `ff37790e`), emulator `Mivu_LaneB` (Pixel 8, API 37), debug build, synthetic data only.

## What works

- Portions are chosen in setup ("Track in portions"), in Settings › Goals ("How you track") or by telling Pip. The goal keeps its gram
  targets; switching off keeps the budget and sizes.
- Pip tags each food with the groups it counts in. The app divides the food's grams by the portion sizes, and Pip reads what is left after
  each log.
- Today and Diary show three tiles with what is left or over, and a Portions | Grams switch. Meal rows, the meal screen and Coach cards show
  what each food cost. A day before the switch to portions stays in grams.
- The food editor's "Counts as" corrects a food by hand; Pip can do the same with `edit_item`. "Portion" is now "Amount eaten", as on iOS.
- "Send my dietitian's plan to Pip" (Goals) and "I have a plan from my dietitian" (setup) save, then open Coach with an unsent message.

## Tests

- Unit, at the product source: `./gradlew :app:testDebugUnitTest`: 564 tests, 0 failed.
- Lint, at `fdc29c332d8745607ed62e86b2696c589b1dd4d3`: 0 errors.
- Emulator, at `fdc29c332d8745607ed62e86b2696c589b1dd4d3`, only the classes this change touches: `PortionsFlowTest`, `MealEditorsTest`,
  `TodayScreenTest`, `OnboardingScreenTest`, `CoachEngineTest`: 95 run, 93 passed. `theFloorIsStatedWhenAPaceWouldGoUnderIt` and
  `leavingTheTargetsDropsTheAnswerOnItsWay` timed out in the height, weight and birth-year steps, which this change does not touch. Both pass
  alone (2 run, 2 passed). It is the intermittent setup timeout on record since 2026-11-30; its cause is still not known.
- The product source adds one fix on top (a hidden invalid number no longer blocks saving goals), covered by
  `GoalEditorValuesTest.switchingNeverLeavesAnUnsavableNumberInAHiddenField`. The emulator classes were not run again for it.
- No full emulator suite was run.

## Reviews

- UX/UI: the screenshots in `android-portions/` (light, dark, font scale 2.0): ship, nothing blocking. Taken from its suggestions: the "Counts as" chips tell
  TalkBack that several can be picked, and a meal's portions take one row each at large text. Kept as on iOS: the Coach card's gram line stays
  above the portions. The screenshots predate both changes.
- Senior QA: @@QA@@

## Blocked (owner)

- Grouping, and reading a dietitian's plan from a photo, with a live ChatGPT account.
- TalkBack by ear, and a physical phone.
