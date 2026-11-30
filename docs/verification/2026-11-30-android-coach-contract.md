# Android Coach contract port verification

Recorded 2026-11-30. Brings Android's Coach engine, tools and rules up to iOS main (`3e792dc4`), without the gluten
checks, Pip notices, side pane, quick prompts or the `f5e481fb` recovery.

- Source SHA tested: `a05829c252fa6cf65f2e119ec15bd3709eca1fdc` (branch `feat/android-coach-contract`, clean tree; docs-only commit follows).
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_Parity_1(AVD)` (emulator-5556,
  API 37) for instrumented tests. The machine was heavily loaded (load average 65 to 120) during the instrumented runs.
- Commands (from `android/`):

  ```sh
  ./gradlew :app:testDebugUnitTest :app:lintDebug --continue
  # one run per class or package, always on emulator-5556
  ANDROID_SERIAL=emulator-5556 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.yakov103.mivu.<package>.<Class>
  ANDROID_SERIAL=emulator-5556 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.package=com.yakov103.mivu.<package>
  ```

## Results

- JVM unit suite: 429 tests, 0 failed (re-run after the review fixes). `CoachToolsTest.declarationsMatchIosGolden` and `fingerprintsMatchIosGolden`
  pass against the unchanged `fixtures/coach/*.json` (35 tools).
- `:app:lintDebug`: 0 errors.
- Instrumented, by package (counts from the JUnit result XML):

  | Run | Tests | Failed |
  |---|---|---|
  | `coach` package | 91 | 2, in `CoachReplyFollowTest`; the class passes alone on re-run |
  | `diary` package | 169 | 0 |
  | `ui.today` | 38 | 0 |
  | `ui.diary` | 10 | 0 |
  | `ui.coach.CoachScreenTest` | 24 | 0 |
  | `ui.coach.CoachModelMenuTest` | 4 | 0 |
  | `ui.today.MealTitleRowTest` | 2 | 0 |
  | `ui.meal.MealDetailScreenTest` | 14 | 0, after updating two heading assertions |
  | `ui.progress` | 19 | 2 in the package run; see below |

- `ProgressScreenTest.weightLedgerPagesAndEdits` fails identically on the merge base `3e792dc4` (checked in a
  temporary worktree), so it is not caused by this change. A second `ProgressScreenTest` method failed in some runs
  with a 10 s wait timeout, a different one each time, under the machine load above; those were not re-run to green.
  The full connected suite in one run was not completed (two attempts were cut off), so it is not claimed.

## Named tests

- Tool contract: `CoachToolsTest` (`declarationsMatchIosGolden`, `fingerprintsMatchIosGolden`,
  `unclearFoodAsksWithItsNameAndOptions`, `packageLabelValuesAreMarkedAsReadFromTheLabel`, `setModelNamesTheModelAsTheyAskedForIt`,
  `copyMealRepeatsASavedMealWithNewItemIDs`, `mealTitleIsOptionalTrimmedAndNeverBlocksLogging`,
  `titleNeverChangesTheCommandFingerprint`, `healthWorkoutsCannotBeClaimedByTheModel`).
- Reply rules: `CoachReplyCheckTest` (general facts, save marker); `CoachEngineTest` (`markerNeverReachesStoredTextAndEnglishClaimsStillNeedAReceipt`,
  `planFoodQuestionKeepsGeneralFacts`, `planQuestionRephrasesOnceAfterAnInventedDiaryNumber`,
  `unclearEatingQuestionAnswersAndLeavesTheFoodInReview`, `onDeviceFoodQuestionStaysStrict`,
  `clearFoodsAreSavedBeforeTheUnclearOneIsAskedAbout`, `modelAskedForInChatIsQueuedAndReported`; 25/25).
- Model switch: `ModelChoiceTest`; `ChatGPTConnectionTest` (`modelAskedForInChatSwitchesOnlyAfterTheTurn`,
  `modelRequestNeverCrossesToOnDeviceOrAnotherAccount`).
- Titles and archive: `DiaryModelsTest` (`titleNamesTheMealOnlyWhileItsFoodsStillMatch`,
  `titleAndHealthWorkoutRoundTripInIosShape`); `CoachWritesTest.coachTitlesMealsAndFoodChangesWithoutATitleFallBackToNames`;
  `CoachReadsTest.coachNeverReadsOrChangesAnImportedHealthWorkout`; `WorkoutBurnLineTest`.
- Compose: `CoachScreenTest` (`optionChipsUnderTheQuestionAnswerItOnTheLatestExchangeOnly` at font scale 2.0,
  `portionQuestionAboutARecordShowsNoRecordChips`), `CoachModelMenuTest`, `MealTitleRowTest`,
  `CoachReceiptPresentationTest.labelOnlyMealsSayTheyCameFromThePackage`.

## Review fixes (same branch)

- Health workouts no longer reach Coach: the context query, the omitted count, `get_progress` (sessions, count and burn)
  and the reply-focus workout all skip `burnSource = health`; the Today and Progress screens still count them.
  Test: `CoachReadsTest.healthWorkoutsAreAbsentFromCoachContextAndProgressButShownOnScreens`.
- `CoachReplyCheck.numbers` now matches iOS: digits in any script, Arabic separators, `73,5`, space and no-break
  groups, and an unreadable number is never grounded. Tests in `CoachReplyCheckTest`.
- The hedged-sentence exemption needs clearly English prose (ASCII and two words English does not share with German,
  Dutch, Italian, Spanish or French); otherwise every number is grounded.
- `ask_clarification` words and `meal_title` trim and check like Swift (whitespace and newlines, every newline character,
  graphemes), and `MealTitle` foods sort by Unicode scalar. As on iOS, a padded option such as `"hummus "` is trimmed
  and accepted; a duplicate after trimming is refused.
- Re-run on emulator-5556 after the fixes: `CoachReadsTest` 6, `CoachContextTest` 9, `CoachEngineTest` 25,
  `CoachWritesTest` 19, `ProgressQueriesTest` 8, `TodayScreenTest` 16, all 0 failed.

## Blocked or not done

- A live ChatGPT check on a phone (label reading, unclear-food options, food-question answers, `set_model`, meal
  titles): blocked, owner.
- Not ported: gluten checks, Pip notices, side pane, quick-prompt chips, `f5e481fb` recovery, `notEligible`, the
  label-photo vision copy size, per-account model memory, model-family upgrades and the undo bar, and non-English diary words for the hedged-sentence exemption.

## Screenshots for UX review

Rendered through Compose tests on emulator-5556 (1080x2400, API 37), synthetic data only, by
`android/app/src/androidTest/java/com/yakov103/mivu/ui/ContractShots.kt`. The class carries `@FixtureSeed`, which
`connectedDebugAndroidTest` excludes (0 tests run when it is named), and also needs the instrumentation argument `shots`. Files are in
`docs/verification/android-coach-contract/`:

| File | Shows |
|---|---|
| `option-chips-light.png`, `-dark.png`, `-font2.png` | Coach: saved-food card, then Pip's question "What is “hummos”?", three option chips and "Something else? Type it" |
| `model-menu-closed-light.png`, `-dark.png`, `-font2.png` | Coach top bar with the model name beside the title (three-model catalog) |
| `model-menu-open-light.png`, `-dark.png` | The same bar with the model menu open |
| `today-meal-titles-light.png`, `-font2.png` | Today with a Coach-titled 3-food meal, an untitled 4-food meal ("Rice, Chicken +2") and a one-food meal |
| `meal-screen-title-light.png` | Meal screen headed with the Coach title |
| `meal-delete-prompt-light.png` | Its delete prompt, "Delete “Egg breakfast” on <date>?" |
| `label-source-coach-light.png`, `label-source-meal-light.png` | A package-label food on the Coach card and on the meal screen ("From package label") |
| `health-workout-light.png` | Read-only Health workout screen: "From Garmin Connect", "Active calories" |

Notes: the model-menu bar is a test host that repeats the Coach `TopAppBar` title row (the real bar lives inside
`MivuApp`), with the profile icon but no history button. Popups and dialogs (open menu, delete prompt) are separate
windows, so they are composited from the window's own view over the screen image, the dialog over a dimmed screen;
the test library's own window capture failed in this runner. Run with
`adb shell am instrument -w -e class com.yakov103.mivu.ui.ContractShots -e shots 1 com.yakov103.mivu.test/androidx.test.runner.AndroidJUnitRunner`
after `installDebug installDebugAndroidTest`, then pull `files/shots` with `run-as`.

## Review round (2026-11-30)

Product source `a05829c252fa6cf65f2e119ec15bd3709eca1fdc` (later commits add screenshots, their test host and this record), emulator `Mivu_Parity_1` (Android 17, API 37).

- Unit: `./gradlew :app:testDebugUnitTest`: 429 tests, 0 failed, including `CoachToolsTest.declarationsMatchIosGolden`, which fails on main. Lint: 0 errors.
- Code review against the iOS source: two blocking findings, both fixed. Health workouts from an imported iPhone diary reached Coach's context and `get_progress` (`CoachReadsTest.healthWorkoutsAreAbsentFromCoachContextAndProgressButShownOnScreens`); the reply number check missed non-Latin digits and comma decimals (`CoachReplyCheckTest`). Also fixed: the hedged-sentence exemption applies only to clearly English prose, and `about`, `options` and `meal_title` trim and count like Swift.
- UX/UI review of the 15 screenshots: ship after fixes. Its one blocking finding, chip labels invisible in dark theme, was the screenshot host missing the app's page colour; the host now has it and the three dark shots were retaken. Kept as on iOS: the delete prompt wording with the stored date, the "+2" short form, and the food row captions.
- Senior QA: the focused classes passed (`CoachScreenTest` 24, `CoachModelMenuTest` 4, `MealTitleRowTest` 2, `MealDetailScreenTest` 14, `CoachReplyFollowTest` 3 when run alone). The walk-through on the emulator is blocked: the device-control tool stopped answering after a host restart ("Remote daemon RPC protocol is incompatible").
- Not verified: anything with a live ChatGPT account (blocked, owner).
