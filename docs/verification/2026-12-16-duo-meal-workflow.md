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

## Gaps

- VoiceOver was not exercised; the day-stepping adjustable action is covered by code review only.
- The simulator has no camera: the timer, lens and flash were checked with the synthetic photo
  and unit tests, not a live preview.
- Coach's pushed meal moves into the side pane on rotation; an open food-item editor sheet on that
  meal closes when it does.
- Closed Duo: the first meal row still sits partly under the capture bar until scrolled.
- At the table, the quick-prompt row can show a portion prompt next to the kitchen "Change portion…".
- The full `Mivu` UI plan was not run; independent UX/UI and senior QA reviews were not run by the
  implementer and are left for the PR.
