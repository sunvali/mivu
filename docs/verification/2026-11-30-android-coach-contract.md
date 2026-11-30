# Android Coach contract port verification

Recorded 2026-11-30. Brings Android's Coach engine, tools and rules up to iOS main (`3e792dc4`), without the gluten
checks, Pip notices, side pane, quick prompts or the `f5e481fb` recovery.

- Source SHA tested: `b5b1b0dfee97fcf09f2830f6db95b0926963ee99` (branch `feat/android-coach-contract`, clean tree; docs-only commit follows).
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

- JVM unit suite: 422 tests, 0 failed. `CoachToolsTest.declarationsMatchIosGolden` and `fingerprintsMatchIosGolden`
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

## Blocked or not done

- A live ChatGPT check on a phone (label reading, unclear-food options, food-question answers, `set_model`, meal
  titles): blocked, owner.
- Not ported: gluten checks, Pip notices, side pane, quick-prompt chips, `f5e481fb` recovery, `notEligible`, the
  label-photo vision copy size, per-account model memory, model-family upgrades and the undo bar, the locale-aware
  number parsing in `CoachReplyCheck.numbers`, and non-English diary words for the hedged-sentence exemption.
