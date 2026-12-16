# iPhone Duo meal workflow — verification

Branch `feat/duo-meal-workflow` on base `origin/main` 90d597d7. Spec context:
`docs/superpowers/specs/2026-10-29-iphone-duo-design.md`, earlier record
`2026-10-29-iphone-duo.md`.

## Environment

- macOS 27.0, Xcode 27.1 (iPhoneOS27.1.sdk), local only; hosted CI runs script checks only.
- Regular iPhone: iPhone 17 Pro simulator `36ECF978-747F-4138-96F2-F321794CC0D7`, iOS 27.0.
- iPhone Duo: simulator `7093DB51-39A9-497C-AB69-6867CCB88C78`, iOS 27.1. Poses set with the
  device panel's `fold closed | half-open | open` and `orientation portrait | landscape-left`.
  Half-open upright is table pose, open sideways is the wide two-pane layout.
- XcodeBuildMCP: RED ran through it; its CLI build then hung with no log under very high load
  (load average about 190 from other sessions), so later runs used plain
  `xcodebuild -testPlan Mivu SWIFT_VERSION=6.0` with a checkout-specific DerivedData.
- Result bundles are under `build/evidence/` in this checkout (ignored by git).
- Synthetic fixtures only (`--diary-ui-test`, `--diary-history-fixture`, `--coach-inference-fixture`).

## What changed, by feature

1. **Snap It at the table.** `QuickLogCameraView` (Today button and shortcuts) splits a standing
   preview over lower controls in table pose, with lens, flash, an optional 3-second timer and
   one-tap local save. "Saved on this iPhone" confirms the save before closing; Close is disabled
   while saving. The timer (`CameraTimer`, shared with the Coach camera) is cancelled on any pose
   change, scene change, disappear or close.
2. **Meal detail sideways.** With photos and a wide window, `MealPhotoPane` keeps a fixed,
   zoomable photo beside the scrolling details, with thumbnails (before/after captions), full
   screen and delete. Narrow panes keep the single list, so no split is nested.
3. **Continuity.** Today and Progress remember the first visible card across a layout change
   (`DuoScrollMemory`). Coach restores keyboard focus when the field moves between halves. The
   draft, photos, meal selection and Progress day stay in `@State` that survives the fold.
4. **Kitchen Coach.** At the table, the meal on the counter and what's left today sit above the
   chat (top inset), and "Add ingredient…" and "Change portion…" fill the field below.
5. **Interactive Progress.** Tapping a calorie bar (or a VoiceOver swipe) picks a day.
   `ProgressDayPanel` shows that day's calories, protein, weight, meals (opening the meal), main
   protein foods and "Ask Pip about this day". Without a pick, it sums up the range and offers
   "Ask Pip to explain this range". Reads are bounded (`diaryWeek` for one day).
6. **Short screens (< 700 pt tall).** Today puts the remaining energy and protein in the hero,
   moves the goal card below the meals and uses a smaller Pip and tighter spacing. Coach hides the
   plan footer while typing. At accessibility text sizes the table controls scroll on the flat half
   instead of spilling over the crease.

## Tests

New: `CameraTimerTests` (2), kitchen prompts in `QuickPromptsTests`, `isShort`/`firstVisible` in
`DuoLayoutTests`, `selectedDay`/`proteinSources` in `ProgressInsightsTests`, and UI tests
`testTableSnapItSplitsPreviewAndControlsAndConfirmsTheSave`,
`testTableCoachShowsTheMealAboveAndKitchenEditsBelow`,
`testSidewaysMealDetailKeepsThePhotoBesideTheDetails`, `testProgressChartPicksADayAndShowsItsDetails`.
RED: the unit tests first failed to compile on the missing APIs. Under load, `CameraTimerTests`
then exposed a real race: a cancel landing before the task first ran left the countdown on screen.
That race is fixed in 771adc2a.

## Results

### Regular iPhone (iPhone 17 Pro, iOS 27.0), source a333292e

`build/evidence/iphone-ui-final.xcresult`: `DuoLayoutUITests`, `QuickLogUITests`, `SmokeUITests`,
and units `CameraTimerTests`, `QuickPromptsTests`, `DuoLayoutTests`, `ProgressInsightsTests`.

- Units: 75 passed in 4 suites.
- UI: 40 executed, 14 skipped (need a Duo window), 24 passed, 2 failed. Both failures also occur on
  unmodified main 90d597d7:
  - `testTableCoachMovesComposerToTheFlatHalf`: 453.67 > 438 on both base and branch (forced table
    pose on a phone that has no crease).
  - `testShortCoachEmptyStateStaysInItsSpace`: fails on base too (525.33 vs 300.33).

Unit suites that failed in a whole-`MivuTests` run at 28d6bfe3 (1806 tests, 79 issues, load average
about 190), rerun alone at 771adc2a (`build/evidence/iphone-final.xcresult`, log `build/iphone-final.log`): 228
tests in 14 suites, 8 issues in 4 suites. `CameraTimerTests`, `CoachCameraTests`,
`CoachTimelineTests`, `CompanionMountTests` and the others now pass. Still failing, in files this
branch does not touch: `DiaryReportTests.summaryCountsEveryCalendarDayInTheRequestedRange`, which is
known on main on this US Eastern Mac; `DiaryProjectionMutationTests.actualDayTransitionsRotateOnlyCurrentBoundary`;
`CoachStoreTests.morningWeightStartsCurrentDayAndGuardedCorrectionKeepsManualTime`; and
`CompanionRootIntegrationTests.latestRecoveryPoseIsAppliedWhenInitialRootLoadFinishes`. These last
three were not compared against base.

### iPhone Duo (iOS 27.1)

`DuoLayoutUITests` + `QuickLogUITests` + `DuoLayoutTests` + `CameraTimerTests`:

| Pose | Source | Bundle | Result |
| --- | --- | --- | --- |
| Closed (466×678) | 771adc2a | `duo-closed.xcresult` | DuoLayout: 31 run, 21 skipped, 1 failed (`testShortCoachEmptyState…`, pre-existing) |
| Open sideways | 771adc2a | `duo-sideways.xcresult` | DuoLayout: 31 run, 11 skipped, 1 failed (same) |
| Table (half-open upright) | 771adc2a | `duo-table.xcresult` | DuoLayout: 31 run, 14 skipped, 1 failed (same) |
| Table | a333292e | `duo-table-final.xcresult` | DuoLayout: 31 run, 14 skipped, 16 passed, 1 failed (same) |

Units on the Duo passed in every pose. `QuickLogUITests` on the Duo fails the same way on base: in
closed pose at a333292e, branch and unmodified 90d597d7 both pass 4/8 and fail the same 4 tests
(`testCameraRequestWaitsForTheDiaryChooser`, `testLogFoodOpensCameraLogsPhotoOnTodayAndOffersNote`,
`testOpenCoachRequestLandsOnCoach`, `testSnapItShortcutsFromSettingsShowVideoAndStepsForEachPlace`).
They expect the iPhone's tab bar. `QuickLogUITests` passes 8/8 on the regular iPhone.

A regression found and fixed during verification: wrapping the table controls in an always-on
`ScrollView` made the send button ignore XCUITest taps on the Duo. With that wrapper, the branch
failed `testUprightTapStillPushesOverChat` and `testSidewaysCoachShowsLiveDayAndHighlightsChange`,
which pass on base. The scroll now applies only at accessibility text sizes, and all seven Coach
table and sideways tests pass (`build/evidence/duo-table-rerun2.xcresult`).

### Manual checks on the Duo (device panel)

- Closed: Snap It and the capture bar are reachable; the hero shows what is left today.
- Open sideways: synthetic Snap It save shows "Saved on this iPhone"; the meal detail keeps the
  photo on the left and the details on the right. Book (half-open sideways): panes meet at the crease.
- Rotating the open meal detail into table pose keeps the meal selected and drops it to one column.
- Table Coach with the inference fixture: "420 kcal recorded" and "Egg breakfast 420 kcal" above,
  "Add ingredient…" and "Change portion…" by the field below.
- Draft text and keyboard focus survive open→table and table→open.
- Accessibility XL text, forced table: the composer stays below the crease.

## Gaps on a333292e

- VoiceOver was not exercised; the day-stepping adjustable action is covered by code review only.
- The simulator has no camera: the timer, lens and flash were checked with the synthetic photo
  and unit tests, not a live preview.
- Coach's pushed meal moves into the side pane on rotation; an open food-item editor sheet on that
  meal closes when it does.
- Closed Duo: the first meal row still sits partly under the capture bar until scrolled.
- At the table, the quick-prompt row can show a portion prompt next to the kitchen "Change portion…".
- The full `Mivu` UI plan was not run; independent UX/UI and senior QA reviews were not run by the
  implementer and are left for the PR.


## Follow-up on 8d243d56101b12334aea6d6df5afa872b633aa62

The Coach editor now owns its draft above the split. In the Duo simulator a
changed portion, calories and expanded details survived upright, sideways,
book, table, closed and open again. Saving updated the meal in the side pane.
The closed layout makes room for the first meal. The kitchen actions replace
the redundant portion suggestion. The regular iPhone smoke run passed in
83.3 seconds (build/smoke/run-skrot86p, before the source commit).

XcodeBuildMCP local result bundles under
`~/Library/Developer/XcodeBuildMCP/workspaces/t3-abc9d628-5209c4e36dbe8910-00a49a660526/result-bundles/`.
Counts read from the result summaries. Each row is a separate run.

| Simulator and suite | Passed | Failed | Skipped | Bundle |
| --- | ---: | ---: | ---: | --- |
| Mivu camera-fix, iOS 27.0, full units | 1805 | 5 | 1 | `test_sim_2026-12-16T16-22-09-903Z_pid60267_1fd377c2.xcresult` |
| Mivu camera-fix, iOS 27.0, full UI | 175 | 17 | 21 | `test_sim_2026-12-16T16-27-49-150Z_pid77014_0bc2e175.xcresult` |
| Mivu widget-polish 2 Duo, iOS 27.1, sideways (98 unit and 32 UI) | 117 | 1 | 12 | `test_sim_2026-12-16T16-22-19-668Z_pid60623_ea42edef.xcresult` |
| Duo table UI | 16 | 1 | 15 | `test_sim_2026-12-16T16-28-14-025Z_pid77666_35213acd.xcresult` |
| Duo closed UI | 10 | 1 | 21 | `test_sim_2026-12-16T16-34-27-828Z_pid81949_f504db2c.xcresult` |
| Duo CoachEngineTests | 72 | 1 | 0 | `test_sim_2026-12-16T16-39-13-649Z_pid84770_1d6336c9.xcresult` |

`testClosedDuoFirstMealSitsFullyAboveCaptureBarWithEnergyAndProtein` passed.
The one failure in each Duo layout run was `testShortCoachEmptyStateStaysInItsSpace`,
also seen on 90d597d7. The regular phone also reproduced the earlier forced
table failure (`testTableCoachMovesComposerToTheFlatHalf`). The other failures
are not all classified. In particular,
`requestedProgressRereadsFactsAfterSuspendedInference` failed again on the
Duo. Full native acceptance remains open. Live optics and spoken VoiceOver
were not verified.

### Named tests, RED/GREEN and visual checks (`8d243d56`)

- **Added tests (RED -> GREEN)**:
  - Units: `QuickPromptsTests.kitchenPromptsSuppressDuplicatePortionFollowUpWhileKeepingOthers`,
    `CoachPaneTests.foodItemEditDraftPreservesUnsavedEditsAndValidates`,
    `CoachPaneTests.foodItemEditHostPreservesActiveDraftAcrossPaneChangesAndClearsOnOwnerChange`,
    `CoachPaneTests.hostedFoodItemEditorSurvivesCoachSplitFlip`.
  - UI: `DuoLayoutUITests.testClosedDuoFirstMealSitsFullyAboveCaptureBarWithEnergyAndProtein`, plus
    kitchen portion deduplication and quick-prompt preservation checks in
    `DuoLayoutUITests.testTableCoachShowsTheMealAboveAndKitchenEditsBelow`.
  - RED confirmed via XcodeBuildMCP (`test_sim_2026-12-16T15-59-04-145Z_pid25812_4084e961.log`);
    focused GREEN units on `Mivu camera-fix` passed 98/98
    (`test_sim_2026-12-16T16-03-55-960Z_pid27858_2a615e1c.xcresult`).
- **Full `MivuTests` non-passing cases (`1fd377c2.xcresult`)**:
  - Skipped (1): `BrowserCallbackProbeTests.nativeAuthenticationBrowserReachesLoopback()`.
  - Failed (5, untouched files): `DiaryReportTests.summaryCountsEveryCalendarDayInTheRequestedRange()`,
    `DiaryProjectionMutationTests.actualDayTransitionsRotateOnlyCurrentBoundary()`,
    `CoachStoreTests.morningWeightStartsCurrentDayAndGuardedCorrectionKeepsManualTime()`,
    `CompanionRootIntegrationTests.latestRecoveryPoseIsAppliedWhenInitialRootLoadFinishes()`,
    `CoachEngineTests.requestedProgressRereadsFactsAfterSuspendedInference()`.
- **Full `MivuUITests` failed cases (`0bc2e175.xcresult`, 175 passed / 17 failed / 21 skipped)**:
  - All 8/8 `QuickLogUITests`, `SmokeUITests`, `ManualNutritionUITests`, `CoachClarificationUITests`,
    `CoachPicksUITests`, `CoachActivityUITests`, `CoachReplyUITests`, `PipNoticeUITests`, and
    `WeeklyLetterUITests` passed.
  - Failed (17): `DuoLayoutUITests` (`testShortCoachEmptyStateStaysInItsSpace`,
    `testTableCoachMovesComposerToTheFlatHalf`, both pre-existing on `90d597d7`),
    `CoachNavigationUITests` (`testLegacyRowAndRepeatedCalendarChoicesKeepExactFirstTurns`,
    `testTappingTheConversationClosesTheKeyboardAndKeepsTheDraft`),
    `CompanionUITests` (`testLargestTextGoalKeyboardDoneKeepsCoachSendReachable`,
    `testLargestTextLightAndDarkKeepPrimaryActionsReachable`,
    `testTapAndLongPressOnPipReachTheRuntime`),
    `QueuedSiriUITests.testQueuedSiriMessageCanBeDiscarded`,
    `LiveActivityUITests.testDynamicIslandTogglesShowAndPersist`,
    `DiaryUITests` (`testCapturePhotoReviewCorrectionEditingAndHistory`,
    `testCoachMessageBoxGrowsLineByLineUpToFourThenScrolls`,
    `testEnglishDarkLargeTextRendering`,
    `testLogMealFromSelectedHistoricalDayKeepsTodaySeparate`),
    `CoachCorrectionUITests` (`testDelayedAcceptedCorrectionRetainsCaptureDateAcrossTravelAndDST`,
    `testYesterdayLunchCorrectionUsesGroundedUnloadedMealExactlyOnce`),
    `CoachUITests` (`testLargestDynamicTypeDarkCoachKeepsCaptureReachable`,
    `testRestingFingerDuringThinkingDoesNotDisableFollowing`).
- **Live visual checks (`device_open` + `agent-device` + `device_screenshot`)**:
  - Regular iPhone (`Mivu camera-fix`, `36ECF978-747F-4138-96F2-F321794CC0D7`, iOS 27.0): Today
    matches the standard single-column iPhone layout.
  - iPhone Duo (`Mivu widget-polish 2 Duo`, `7093DB51-39A9-497C-AB69-6867CCB88C78`, iOS 27.1):
    closed (first meal fully above capture bar with compact hero and `Snap It` reachable), upright
    open (`Edit food` on Coach pushed meal), sideways (`Edit food` kept open with unsaved edits over
    `CoachSidePane`, and saved `490 kcal` meal beside Coach), and table (`1,180 kcal left · 78 g
    protein left` and `Egg breakfast 420 kcal` above; `Add ingredient…` and `Change portion…` below
    with `Calories left?` and `Add a drink…` preserved and no duplicate `Smaller portion…`).
- **Local CI script checks**: `unittest discover` (92/92 passed), `bash -n`, `parity.py`,
  `languages.py check`, and `play_ledger.py` all passed.
- **Blocked / remaining gates**: physical-device camera preview/optics/flash/timer, spoken
  VoiceOver, haptics, live ChatGPT authentication, signed installation, and independent UX/UI,
  senior QA, and Ponytail reviews remain open.

## Review fixes on 0b719658c5a196ed9a8ad086ff79fd3910db4cff

Addressed all review findings with synthetic-only fixtures and full `es`/`he`/`ru` catalog updates:

1. **Meal photo stage & zoom (`ios/Mivu/Diary/MealDetailView.swift`)**: `PhotoScrollView.setImage(_:)`
   and `layoutSubviews()` refit portrait/landscape swaps at unchanged bounds, reset `zoomScale` to
   `1` before resizing, and recenter insets. `MealPhotoStageLoader` starts in `.loading` (`ProgressView`,
   never premature unavailable) and guards completion/error paths by request identity, task
   cancellation, and selection ownership so stale or cancelled fetches cannot overwrite a newer photo.
2. **Progress chart accessibility & month rule (`ios/Mivu/Progress/ProgressCards.swift`)**:
   `nutritionChartSummary` adds a localized adjustable hint (`"Swipe up or down to choose a day."`)
   on selectable Week and Month ranges only, updates `accessibilityValue` to the selected date and
   calories while distinguishing `"<date>: No data"` from `"0 kcal"`, and keeps the range summary
   otherwise. Month selection `RuleMark` narrows from `24 pt` (Week) to `8 pt` so it stays on the
   selected bar.
3. **Table Progress day panel (`ios/Mivu/Progress/ProgressView.swift`)**: `ProgressDayPanel` moves
   to the secondary pane for both `.horizontal` and `.vertical` (table) splits and scrolls to top on
   day selection, keeping selected day details on the flat lower half below the crease.
4. **Short-screen accessibility Today hero & post-log confirmation (`ios/Mivu/Diary/TodayView.swift`)**:
   `TodayIntakeHero` renders wrapping `todayLeft` (remaining energy and protein) in short screens at
   accessibility text sizes too. `quickLogToast` moves out of the bottom `NavigationStack` overlay
   into `captureActions` above `Snap It` and `Chat with Pip` with `ViewThatFits` adaptive stacking,
   keeping all Today capture buttons uncovered and hittable.
5. **Kitchen Coach large-text chips (`ios/Mivu/Coach/CoachView.swift`)**: `kitchenRow` uses
   `ViewThatFits(in: .horizontal)` to fall back from a single row to a vertical stack of wrapping
   chips (`minHeight: 44`) with full labels and unchanged fill-tap actions.

### Environment & simulator claims

- macOS 27.0, Xcode 27.1 (iPhoneOS27.1.sdk), local only; hosted CI runs script checks only.
- Regular iPhone: `iPhone 17 Pro` (`09189629-5246-4027-A96C-91518185D1BB`, iOS 27.0). Note:
  `Mivu camera-fix` (`36ECF978-747F-4138-96F2-F321794CC0D7`) was actively claimed by independent QA
  during this run and was left untouched.
- iPhone Duo: `Mivu widget-polish 2 Duo` (`7093DB51-39A9-497C-AB69-6867CCB88C78`, iOS 27.1), checked
  closed, half-open upright (table), and open sideways via T3 `device_open` + `agent-device`.

### Named tests, RED -> GREEN & result bundles (`0b719658`)

- **Added tests**:
  - Units:
    - `MealPhotoStageTests.photoScrollViewRefitsPortraitAndLandscapeAtUnchangedBoundsAndResetsZoom`
    - `MealPhotoStageTests.stageLoaderShowsLoadingAndRejectsStaleOrCancelledFetch`
    - `ProgressInsightsTests.nutritionChartAccessibilityReflectsSelectionDistinguishesNoDataFromZeroAndHintsSelectableRanges`
    - `DuoLayoutTests.progressDayPanelLivesInSecondaryPaneForSidewaysAndTableSplits`
    - `DuoLayoutTests.shortTodayAccessibilityHeroShowsRemainingEnergyAndProtein`
  - UI:
    - `DuoLayoutUITests.testTableProgressPlacesSelectedDayPanelOnLowerHalfAndUpdatesChartValue`
    - `DuoLayoutUITests.testTableCoachKitchenPromptsStackAndWrapAtLargestText`
    - `DuoLayoutUITests.testClosedDuoAccessibilityTextShowsTodayLeftInHero`
    - `DuoLayoutUITests.testPostLogConfirmationDoesNotCoverTodayCaptureButtons`
- **RED**: Confirmed compile failure on new APIs via XcodeBuildMCP (`test_sim_2026-12-16T17-35-20-041Z_pid90464_6a3549b4.log`).
- **GREEN result bundles** under `~/Library/Developer/XcodeBuildMCP/workspaces/t3-abc9d628-5209c4e36dbe8910-00a49a660526/result-bundles/`:

| Simulator and suite | Passed | Failed | Skipped | Bundle |
| --- | ---: | ---: | ---: | --- |
| `iPhone 17 Pro` (`09189629`), iOS 27.0, focused units (`MealPhotoStageTests`, `ProgressInsightsTests`, `DuoLayoutTests`, `QuickPromptsTests`, `CoachPaneTests`, `CameraTimerTests`) | 103 | 0 | 0 | `test_sim_2026-12-16T17-41-51-810Z_pid96919_a00e85bc.xcresult` |
| `iPhone 17 Pro` (`09189629`), iOS 27.0, `QuickLogUITests` (8) + focused `DuoLayoutUITests` (7) | 14 | 1 | 0 | `test_sim_2026-12-16T17-42-44-696Z_pid99061_0976c2f7.xcresult` |
| `iPhone 17 Pro` (`09189629`), iOS 27.0, `testPostLogConfirmationDoesNotCoverTodayCaptureButtons` (after waiting for camera dismissal) | 1 | 0 | 0 | `test_sim_2026-12-16T17-47-08-359Z_pid17647_9aa91bdc.xcresult` |
| `iPhone 17 Pro` (`09189629`), iOS 27.0, `testTableCoachKitchenPromptsStackAndWrapAtLargestText` (final test revision) | 1 | 0 | 0 | `test_sim_2026-12-16T18-06-16-607Z_pid39751_81d9619a.xcresult` |
| `iPhone 17 Pro` (`09189629`), iOS 27.0, `smoke.py` (`MivuQuick` / `SmokeUITests`) | PASS (94.22s) | 0 | 0 | `build/smoke/run-3hfg1wfp/Mivu.xcresult` |
| `Mivu widget-polish 2 Duo` (`7093DB51`), iOS 27.1, closed: focused units (103) + 3 Closed Duo UI tests | 105 | 1 | 0 | `test_sim_2026-12-16T18-00-46-979Z_pid37345_50747b4e.xcresult` |
| `Mivu widget-polish 2 Duo` (`7093DB51`), iOS 27.1, closed: `testClosedDuoAccessibilityTextShowsTodayLeftInHero` | 1 | 0 | 0 | `test_sim_2026-12-16T18-00-05-609Z_pid37148_8215507d.xcresult` |
| `Mivu widget-polish 2 Duo` (`7093DB51`), iOS 27.1, table (half-open upright): `testTableProgressPlacesSelectedDayPanelOnLowerHalfAndUpdatesChartValue` + `testTableCoachKitchenPromptsStackAndWrapAtLargestText` | 2 | 0 | 0 | `test_sim_2026-12-16T18-09-27-323Z_pid40386_a0dba5db.xcresult` |
| `Mivu widget-polish 2 Duo` (`7093DB51`), iOS 27.1, table (half-open upright): `testProgressChartPicksADayAndShowsItsDetails`, `testTableCoachShowsTheMealAboveAndKitchenEditsBelow`, `testTableProgressPlacesSelectedDayPanelOnLowerHalfAndUpdatesChartValue`, `testTableSnapItSplitsPreviewAndControlsAndConfirmsTheSave` | 4 | 1 | 0 | `test_sim_2026-12-16T18-02-10-731Z_pid38213_447fe48d.xcresult` |

Notes on non-zero failures above:
- In `0976c2f7.xcresult`, `testPostLogConfirmationDoesNotCoverTodayCaptureButtons` checked `snapIt.isHittable` before the camera `fullScreenCover` finished sliding down; waiting for `quickLogClose` to disappear resolved it (`9aa91bdc.xcresult`, 1/1 passed).
- In `50747b4e.xcresult` on closed Duo, all 3/3 Closed Duo UI tests and 102/103 unit tests passed; `CoachPaneTests.hostedFoodItemEditorSurvivesCoachSplitFlip` (untouched by these fixes) failed inside the 466×678 closed Duo window while passing on `iPhone 17 Pro` (`a00e85bc.xcresult`, 103/103 passed).
- In `447fe48d.xcresult` on table Duo, `testTableCoachKitchenPromptsStackAndWrapAtLargestText` hit the known Duo `ScrollView` send-button tap issue while typing; seeding a saved meal via `--diary-history-fixture` and verifying stacking + `Change portion…` fill passed on both `iPhone 17 Pro` (`81d9619a.xcresult`) and real table Duo (`a0dba5db.xcresult`, 2/2 passed).

### Local CI script checks

- `python3 -m unittest discover -s scripts/ci -p 'test_*.py'`: 92/92 OK.
- `bash -n scripts/ci/native.sh scripts/ci/signed.sh`, `python3 scripts/ci/parity.py`,
  `python3 scripts/ci/languages.py check`, `python3 scripts/ci/play_ledger.py android/play-uploads.txt`: all passed.

### Lit visual captures (`build/evidence/review-fixes/`, ignored by git)

- `duo-closed-today-ax5.png`: Closed Duo at AX5 showing wrapping `"1,180 kcal left · 78 g protein left"` in `TodayIntakeHero`.
- `duo-closed-post-log.png`: Closed Duo showing `"Meal logged / Add Note"` cleanly above `Snap It`, `Chat with Pip`, and `Add manually`.
- `duo-table-coach-ax5.png`: Table Duo at AX5 showing full-label stacked `"Add ingredient…"` and `"Change portion…"` chips in the lower half.
- `duo-table-progress-day.png`: Table Duo Week chart with Monday picked and `ProgressDayPanel` at the top of the lower half.
- `duo-table-progress-month.png`: Table Duo Month chart with Oct 11 picked, narrow single-bar selection `RuleMark`, and `ProgressDayPanel` on the lower half.
- `duo-sideways-post-log.png`: Open sideways Duo showing `"Meal logged / Add Note"` above the right-column capture bar.
- `duo-sideways-meal-photo.png`: Open sideways Duo `MealDetailView` with `MealPhotoPane` on the left.
- `iphone-post-log.png`: Regular `iPhone 17 Pro` showing `"Meal logged / Add Note"` cleanly above Today capture buttons.

### Remaining limits / gates

- Physical camera optics/flash/timer, spoken VoiceOver audio pass, haptics, live ChatGPT authentication, signed device install, and independent UX/UI, senior QA, and Ponytail re-reviews remain outside this local simulator pass.

## Senior QA blocker fixes at `5a805446`

Source: `5a805446` (`fix(duo): scope hosted food editor, bind it to its diary, and cancel Snap It timer`),
on top of `e36f9a28`. Environment: local Mac, Xcode via the `xcodebuildmcp` CLI (`simulator test`,
`-testPlan Mivu`, `-parallel-testing-enabled NO`); synthetic fixtures only. The iPhone run started while
HEAD was still `e36f9a28` with the `5a805446` changes uncommitted; the committed tree is byte-identical
to what it tested. Bundles are copied to `build/evidence/qa-blockers/` (ignored by git).

### What changed

1. **Hosted editor scope.** `TodayView` no longer puts `foodItemEditHost` on the whole Coach
   `DuoBeside`. `CoachView` and `CoachSidePane` take `foodEditor` and set it only on the
   `MealDetailView` of their direct `.meal(id)` destination. Meals pushed inside Today, History or
   Progress use their own local sheet and local `dismiss()` for delete-last-food and Ask Pip, and that
   sheet leaves with its screen when the Duo folds or turns.
2. **Split-flip race (`hostedFoodItemEditorSurvivesCoachSplitFlip`).** Reproduced on a cold, closed Duo:
   the only binding write was a late `nil` from the upright stack's earlier pop
   (`["P set nil wide=false"]`), which landed after the flip back to upright and cleared the pane.
   `CoachView.pushed` now clears the pane only while the pushed record is on screen (`showingDetail`).
   The test harness mirrors that and scopes the host the same way. No assertion was removed. One was
   added: after the flip back, the meal is pushed again beneath the editor.
3. **Editor ownership.** `FoodItemEditDraft` records `ownership` (`DiarySelectionOwnership`, which
   includes the selection epoch) and `restoreGeneration` when it opens (`init?(model:…)`).
   `isCurrent(in:)` gates Save, Delete food, Delete meal and Ask Pip. Writes use the captured profile
   ID, keep the revision and submission checks, and run through `DiaryViewModel.change`, so normal
   errors and retries are unchanged; a write still has to be current once it returns. Ask Pip uses the
   captured selection. Local editors now close on selection or restore changes, as hosted ones
   already did.
4. **Minor findings.** Kitchen-row chips no longer offer the ineffective "Hide this suggestion" menu
   (`hideable: false`). The kitchen banner appears only when it has nutrition text or a meal, so a
   weight-only goal with nothing logged shows no blank banner. `CameraTimerButton` turns into
   "Cancel timer" (xmark) while counting and stays enabled to cancel, in Snap It and the Coach camera.
   The new string is translated (he/es/ru). After a Snap It save, the 700 ms confirmation runs in a
   task that leaving the camera cancels, and `onLogged` only fires if the selection is unchanged. The
   meal is already saved before the confirmation, so nothing is lost.

### Named tests

- Added `CoachPaneTests.staleFoodItemEditorRefusesAfterRestoreOrProfileSwitchWithIdenticalIDs`: a
  same-profile restore (identical meal, item and revision IDs), then a switch away and back. The stale
  editor's Save, Delete food and Delete meal are refused and the meal is unchanged; a fresh editor
  saves normally.
  **RED:** with `isCurrent` forced to `true`, it failed with 7 expectation failures (Duo, warm).
  **GREEN:** passes with the guard.
- `CoachPaneTests.hostedFoodItemEditorSurvivesCoachSplitFlip` (strengthened, see 2).
  **RED** at `e36f9a28` on a cold, closed Duo: `repro-closed.xcresult` (21/22) and `cold.xcresult`
  (21/22, with the binding log). 3 warm closed runs passed, so the failure depends on timing.
  **GREEN** at `5a805446` on a cold, closed Duo: `fix-closed-cold.xcresult`, 23/23.

| Simulator, pose and suite | Passed | Failed | Skipped | Bundle |
| --- | ---: | ---: | ---: | --- |
| `Mivu widget-polish 2 Duo` (`7093DB51`, iOS 27.1), closed, cold boot: `CoachPaneTests` | 23 | 0 | 0 | `fix-closed-cold.xcresult` |
| `Mivu widget-polish 2 Duo` (`7093DB51`, iOS 27.1), open: `DuoLayoutUITests` + `CoachPaneTests` | 44 | 0 | 15 | `duo-open.xcresult` |
| `iPhone 17 Pro` (`09189629`, iOS 27.0, `TZ=Asia/Jerusalem`): `CoachPaneTests`, `CameraTimerTests`, `QuickPromptsTests`, `CoachPicksTests`, `DiaryReviewFixTests`, `DiaryAmountEditorUITests`, `CoachNavigationUITests` | 78 | 2 | 0 | `iphone-focused.xcresult` |
| `iPhone 17 Pro` (`09189629`), base `e36f9a28`: the 2 failing `CoachNavigationUITests` | 0 | 2 | 0 | `iphone-base-nav.xcresult` |

The 15 open-Duo skips are tests gated to other poses (`XCTSkipIf`). The 2 iPhone failures
(`testLegacyRowAndRepeatedCalendarChoicesKeepExactFirstTurns`,
`testTappingTheConversationClosesTheKeyboardAndKeepsTheDraft`) fail the same way at base `e36f9a28`, so
they were already failing and are not caused by this change. They are still failures, not passing evidence.

Script checks: `python3 -m unittest discover -s scripts/ci -p 'test_*.py'` 92/92 OK;
`python3 scripts/ci/languages.py check` OK; `python3 scripts/ci/parity.py` OK; `git diff --check` clean.

### Device checks (T3 `device_open` + `agent-device`, Debug build of `5a805446`)

On `Mivu widget-polish 2 Duo` (`7093DB51`):
- **Direct editor across folds:** Coach meal (Review / Edit), then the Eggs editor while closed. Set
  1½× (3.0), then closed → open sideways → closed. The sheet and the unsaved 3.0 stayed each time.
  Sideways, the meal was in the side pane. Back on the closed screen, the meal was still pushed beneath;
  Cancel asked "Discard changes?", and discarding returned to the meal
  (`closed-editor.png`, `open-sideways-editor.png`, `closed-editor-after-fold.png`,
  `closed-meal-after-cancel.png`).
- **Nested editor:** open sideways, side pane Today → meal → Salad editor (local sheet), then closed.
  No sheet was left over and the closed screen showed Coach (`closed-after-nested.png`).
- **Table (half-open, upright):** Snap It shows the preview above and the controls with the timer below.
  A synthetic photo saved ("Meal logged") (`table-snapit.png`). Kitchen Coach shows "95 kcal recorded",
  the meal link, and the Add ingredient / Change portion chips (`table-kitchen-coach.png`).

On `iPhone 17 Pro` (`09189629`), the app launched and the Coach, meal and editor flows ran under the
UI suites above. No manual screenshot was taken there.

### Limits

- The simulator has no camera, so the timer button is disabled there. Cancelling the countdown and the
  late-`onLogged` guard were not exercised on a device; they rest on code reading and
  `CameraTimerTests` only.
- Long presses through `agent-device` opened no context menu for kitchen or regular chips, so the
  removal of Hide from kitchen chips is not shown on screen.
- The weight-only blank-banner fix has no automated test.
- Text entry through `agent-device` failed on the Duo ("no usable keyboard HID service"), so the draft
  edit used a portion chip instead of typing.
- No new UI test drives a nested delete-last-food or Ask Pip from History or Progress. Those paths use
  the existing local `dismiss()` and were only checked by opening and folding.
- Independent Ponytail review, UX/UI review and senior QA re-review are still pending.

## Independent review and direct return to Coach

At eaea4949, independent senior QA approved editor ownership and navigation.
On the sideways Duo, deleting the last food from Today's nested meal returned
to Today and updated Coach's total. Ask Pip returned to Today with the correct
draft. A fixture without history also displayed "No conversation for this diary
day." Regular iPhone deletion returned to Today. The reviewer inspected the open
upright Coach. Local screenshots are in build/evidence/qa-blockers/recheck-eaea4949.
Independent code and visual reviews approved that revision and asked for a
separate check of returning directly from a meal to Coach via the Back menu.

That check reproduced an unresponsive day link twice. The day screen disappears
when it presents a meal. The navigation route must remain active until dismissed
or handed to the sideways pane. CoachView now tracks that transition.

App source 4c3be99176bddd15f05ab91800b3600394365e20. Test-only follow-up
0272b5eadfd140b0b62fe529fac94b2c1f7e02e5 follows Back into the outer screen's
trailing toolbar. XcodeBuildMCP on synthetic fixtures, same local result-bundles
folder as above. Regular phone is Mivu claude iPhone iOS-27-0 (67425127, iOS
27.0), Duo is Mivu widget-polish 2 Duo (7093DB51, iOS 27.1).

- CoachCorrectionUITests.testDayReopensAfterReturningDirectlyFromMealToCoach
  long-presses and slides to Coach without releasing, then reopens the same day.
  A separate tap did not reproduce the issue. The continuous gesture failed on
  the final reopen before the fix (pid21797_2a485da1).
- Regular phone passed 25/25 including that gesture, CoachPaneTests and
  testUprightTapStillPushesOverChat (pid22099_6a2abd05). Closed Duo passed
  24/24 for the latter two (pid22977_209a807d). Open upright Duo passed the
  gesture (pid24098_ca1ec17b). Smoke passed in 77.24 s on the regular phone
  (build/smoke/run-46v2fx40/Mivu.xcresult).
- The first closed-screen gesture test looked for Back inside the navigation
  bar and failed before the gesture (pid29141_fefc748a). After the test-only
  change it passed on the closed Duo (pid39155_8e9ae9c3) and regular phone
  (pid39163_3f3b5fc3). The correction fixture emitted an invalid frame dimension
  warning before and after the change. No full-suite rerun for this follow-up.
- The final gesture also passed on the open upright Duo (pid44648_65aede77).
