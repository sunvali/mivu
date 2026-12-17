# Skipping missed and half-logged days with Coach

Behavior: [Skipping missed and half-logged days](../development/coach-chat-behavior.md#skipping-missed-and-half-logged-days).
Branch `feat/coach-skip-days`, from `main` at `ccd09693`.

## What changed

- Coach finds past days with nothing logged, or under half of that day's
  calorie target, in any period the person names (30 days by default).
- A card lists them, all ticked. The person unticks days that were real and
  skips the rest with one tap. "Detect missing or half days and make them
  ignored" skips them at once. Food is kept; one Undo restores the group.
- Pip offers the list after days away and when 3 or more of the last 14 days
  look half logged.
- The turn gained one optional field, `dayReview`; older archives still import.

## Evidence

Source `34068631c5cfcd1c1be89950e961bc1034d46291`, except where a row names its
parent `e5042865e198a253f030fa9e53bdea8e8fd79e38`, which lacks only the one
condition that keeps Undo from removing the open day. Xcode 27.2 (27B52), macOS
27.0.1. Regular iPhone: iOS 27.0 simulator "Mivu skip-days" (iPhone 17 Pro,
`047F6446-3D34-4D13-8CF3-5C5B21058616`). Duo: iOS 27.1 simulator "Mivu
skip-days Duo" (iPhone Duo, `CE0C34EC-E8AE-4842-826E-21AD1481A503`). Plain
`xcodebuild test -testPlan Mivu` with `TEST_RUNNER_TZ=Asia/Jerusalem`, not
XcodeBuildMCP's test tool. Synthetic diaries and scripted Coach replies only.

| Run | Device | Result |
| --- | --- | --- |
| DayReviewTests | iPhone and Duo | 17 tests, all passed on each |
| DayReviewUITests | iPhone and Duo | 2 tests, all passed on each |
| PipNoticeUITests, CoachPicksUITests (`e5042865`) | iPhone | 6 tests, all passed |
| Whole `MivuTests` plan (`e5042865`) | iPhone | 1,834 tests, 31 test functions failed; see below |
| `python3 scripts/ci/languages.py check` | | passed |

The whole unit plan is not clean on this Mac, with or without this change. On
an untouched checkout of `ccd09693` 34 test functions failed. The suites that
failed here were run again on the final source without parallel testing.
Everything passed except four tests that also fail on `ccd09693`:
`morningWeightStartsCurrentDayAndGuardedCorrectionKeepsManualTime`,
`actualDayTransitionsRotateOnlyCurrentBoundary`,
`summaryCountsEveryCalendarDayInTheRequestedRange` and
`latestRecoveryPoseIsAppliedWhenInitialRootLoadFinishes` (two failures in two
runs of its suite alone, on `ccd09693` and here).

Looked at on screen: the list and the result card on the iPhone (light, dark,
Hebrew, accessibility text size) and on the Duo closed and open.

Found in review and fixed, each with a test or a screen check: Undo left empty
days marked in the Diary; Today kept repeating Pip's offer after the days were
skipped; Undo of a year-long gap read the whole chat once per day; Undo could
remove a day that a hand-entered, later moved meal still names, which would
have blocked export and backup.

## Not checked

- A live model choosing between showing the list and skipping at once. The
  tool rules are covered with scripted replies only.
- VoiceOver by ear, and a physical phone.
- The full UI plan.
- Android: not ported. It drops the card from a transferred archive; the day
  marks themselves carry over.
