# Android Today: blank day, Coach progress, steering toward Pip

Ports iOS #133 (blank Today reads 0), #188 (Coach progress on meal rows) and #186 with #158, #192, #195 (Pip-first logging and the Today capture bar) to Android.

## Source and environment
- Source: `068bc7f2d7b7895946d4d7795b2277db4b08b32f` on branch `feat/android-manual-entry` (base `3e792dc4`); the commit after it adds only this record and `docs/parity.md`.
- Emulator: `Mivu_Parity_3` (`emulator-5560`), Android 17, API 37, arm64-v8a. Gradle with Android Studio's JBR.

## Commands and results
- `./gradlew :app:testDebugUnitTest`: 403 tests, 1 failed. The failure is `CoachToolsTest.declarationsMatchIosGolden`, which already fails on main and is not part of this change. New: `DiaryMathTest.onlyAnEmptyDayDisplaysZero`, `TodayViewModelTest.savedMealShowsOnlyLiveCoachWork`; `TodayViewModelTest.emptyDay` and `noActiveDay` now expect 0.
- `./gradlew :app:lintDebug`: BUILD SUCCESSFUL, 0 errors.
- Compose tests, one class per run with `ANDROID_SERIAL=emulator-5560 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<class>`:
  - `ui.today.TodayScreenTest`: 20 passed, 0 failed (new: `blankDayReadsZero` replacing `kcalIsDashWhenNull`, `snappedMealShowsThinkingOnTodayUntilCoachFinishes`, `captureBarLeadsWithSnapItAndKeepsManualAsALink`, `captureBarStacksAtDoubleFontScale`, `snapItAndChatWithPipCallTheirHandlers`).
  - `ui.diary.DiaryScreenTest`: 11 passed (new: `dayAddMenuLogsWithPipQuotingTheDay`).
  - `ui.manual.ManualNutritionScreenTest`: 10 passed (new: `describeBoxSendsTextToPip`, `askPipFailureKeepsTheTextAndSaysSo`, `photoOpensSnapItAndAsksBeforeDiscardingTypedText`, `describeBoxIsHiddenWhenNoModelCanAnalyze`).
  - `diary.MealCoachStateTest.capturedMealCarriesItsUnfinishedCoachState`: 1 passed (iOS `capturedMealCarriesItsUnfinishedCoachState`, also checks the Diary day list).
  - `ui.composer.MealComposerScreenTest`: 9 passed (it uses the sample-mode `logMeal` button).
- Not run: the full instrumented suite, other classes, a physical device, TalkBack by hand.

## Screenshots (`docs/verification/android-today-manual/`)
Light unless named: `today-blank-light`, `today-meals-light`, `today-coach-thinking-light`, `manual-describe-light`, `diary-day-menu-light`, `today-blank-dark`, `today-meals-dark`, `today-blank-fontscale-2` (font scale 2.0).
- `today-coach-thinking-light` and `manual-describe-light` come from a temporary test that rendered the screen directly (removed after use): in the real app no ChatGPT account is connected on the emulator, so the describe box is hidden and the background worker moves a seeded turn to "Waiting for connection" within seconds. That wording is the app's own result and was seen in the app; "Thinking…" is the Compose test's analyzing state.

## Differences from iOS
- Android's own capture flows (Snap It, Coach send) do not create a turn that names a meal, so the row state shows for such turns only (imported iOS diaries, tests).
- "Log with Pip" in the Diary menu opens Coach quoting the day; Android has no seek to that day's conversation.
- Snap It on Today opens the existing Coach camera (it does not log a photo without a chat), the Snap It tip, the sideways Duo layout and the scroll-indicator flash are not ported.
- At font scale 2.0 the stacked bar takes about 40% of the screen; iOS caps its sizes, Android does not.
- "Ask Pip" in the manual form uses `CoachViewModel.tell`, which saves the text as its own Coach message under one ID per text and leaves the composer's draft alone.
