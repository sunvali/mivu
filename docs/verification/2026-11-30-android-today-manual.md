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

## Review round (2026-11-30)

Source `9086c96fa11c5dd751410c65aacd5266fc510680`, emulator `Mivu_Parity_3` (Android 17, API 37).

- Unit: `./gradlew :app:testDebugUnitTest`: 403 tests, 1 failed (`CoachToolsTest.declarationsMatchIosGolden`, failing on main, fixed by the Coach contract change). Lint: 0 errors. `TodayScreenTest` 20/20, `CoachComposerTest.tellSavesItsOwnMessageAndKeepsTheComposerDraft` 1/1 (new).
- Code review: no blocking findings. It confirmed the gap named above: Android's own captures do not link a Coach turn to a meal, so the row state appears only for turns that carry one. Fixed here: Ask Pip restores the composer's own draft when the form closes mid-send; the Today bar takes touches that miss its buttons; an unknown Coach state is skipped instead of failing the Today refresh.
- UX/UI review of the screenshots: ship after fixes. Fixed here: at large text the Snap It button drops its second line, so more of the day stays in view. Kept as on iOS: the two buttons with "Add manually" as a link, the describe box wording and the Diary menu order.
- Senior QA walk-through on the emulator: blocked. The device-control tool stopped answering after a host restart ("Remote daemon RPC protocol is incompatible"); the evidence above is from Compose tests and their screenshots.

## Rerun after rebase (2026-12-16)

Rebased on main `64e226b0f4eba8a45a7e72e0be039df628dc08ab` (with #144 and #208; the Coach contract commits it was
stacked on merged as #201); source `936a67f00670b39795f22b834048d32bf68ad745`. macOS arm64, Android Studio JBR, emulator 37.2.12,
AVD `Mivu_API37` (Pixel 8, API 37.0 Google Play arm64), system animations on.
- `./gradlew :app:testDebugUnitTest`: 459 tests, 0 failed.
- Instrumented: `DiaryScreenTest` 11/11, `ManualNutritionScreenTest` 10/10, `MealCoachStateTest` 1/1,
  `MealComposerScreenTest` 9/9, `CoachComposerTest` 28/28.
- `TodayScreenTest`: 19 of 20 in the class run; `logWithPipSelectsCoach` timed out once, then passed alone 2 of 2 here
  and 2 of 2 on main (intermittent; the carried items already list it). It passed in the first class run.
- With system animations off, `pipHoldsStillBelowHalfVisible`, `pipStopsWhenScrolledAwayAndResumes` and
  `CoachComposerTest.failedRetakeKeepsOldPhoto` time out; they pass with animations on. Run these suites with
  animations on.
- Rebased again on main `ef9c97a5eebdc5ff002959b4692bc8ca3201e4fc` (after #209, support rows; no conflicts, shared files
  `MivuApp.kt`, `CoachViewModel.kt`, `TodayViewModel.kt`). Source `76edfd0ab3449ff9cd1de80a9502ab6e36e37697`: unit 480 tests, 0 failed;
  `CoachComposerTest` 30/30, `CoachScreenTest` 25/25, `TodayScreenTest` 20/20, `SupportRowsTest` 4/4.
