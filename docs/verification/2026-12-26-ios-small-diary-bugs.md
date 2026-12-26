# Small iOS diary bugs found during the Android catch-up

Branch `fix/ios-small-bugs`, rebased on `main` at `2c820822`.

## What changed

- Skip card: a day counted by hand, or with new food still being read, leaves the card and is not skipped.
- Skip card: a double tap on Skip or Undo no longer reverses itself or shows an error.
- Coach's automatic retry looks at meals on every day, so it stays quiet after the day rolls over.
- Draft photos: the remove badge no longer covers the middle of the photo.
- A correction awaiting review shows its own gluten marks and portions on its card.
- Progress asks for a calorie goal only when none is set.
- "1½" reads the right way round in Hebrew, in Coach replies too.

## Evidence

Source `e0200c5efac518d6e6400a2d7f86ad12704c0124`. Xcode 27.3 (27C47). Regular iPhone: iOS 27.0 simulator (iPhone 17 Pro,
`3462802E-0821-4BF4-A221-4309FECD94FF`). Duo: iOS 27.1 simulator (`CFE58037-8327-4B2F-A935-BDB70A60FB10`).
Plain `xcodebuild` with `TEST_RUNNER_TZ=Asia/Jerusalem`; synthetic diaries and scripted replies only.

| Run | Device | Result |
| --- | --- | --- |
| DayReviewTests, ProgressInsightsTests, CoachReceiptPresentationTests, CoachRecoveryTests, PortionsTests, CoachReplyLinesTests | Duo | 138 tests, all passed |
| DayReviewUITests, CoachHistoryUITests `testTappingTheMiddleOfADraftPhotoKeepsIt` and `testCameraDraftDoesNotAutoSubmit` | iPhone | 4 tests, all passed |
| SmokeUITests | iPhone | 1 test, passed |
| `python3 scripts/ci/languages.py check` | | passed |

Each new test failed on the unfixed code first, except `undoneDaysCanBeSkippedAgainFromTheCard`, which guards
behavior that already worked. The skipped-again double tap was reproduced by hand on the unfixed build
(two taps 200 ms apart on Undo left "Skipped 10 days") and is gone on the fixed one.

By eye, before the rebase, on the iPhone and on the Duo closed and open: every item above, using a temporary fixture that is not in the
branch for the waiting correction and the day rollover. Coach replies with halves were checked by test only.

Known: a skip card saved by an earlier version drops a day that was already counted by hand before Coach skipped it by
name and the skip was undone; asking Coach again still skips it.

Not checked: a live model, VoiceOver by ear, a physical phone.
