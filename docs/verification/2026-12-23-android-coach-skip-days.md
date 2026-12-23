# Android: skipping missed and half-logged days with Coach

Recorded 2026-12-23. Milestone M13 of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md),
matched to iOS 1.12.0 (`84543375`; iOS #216). Behavior:
[Skipping missed and half-logged days](../development/coach-chat-behavior.md#skipping-missed-and-half-logged-days).
Synthetic data and scripted replies only.

- Source SHA tested: `02c66627a7d5ac79619c5fa76b9c2bf8009e2f8e` (branch `feat/android-coach-skip-days`, on `0c91479e`), and after
  the rebase on `c9c7ab50` as `47eca9ae26c2097a0fe07410200d0514dcfde4e0`, then with the double-tap fix as
  `2fd5da5818d7143795aa805f9974a316e80cbfbc`; a docs-only commit follows.
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_LaneA` (emulator-5580, API 37).
- Commands: `./gradlew :app:testDebugUnitTest :app:lintDebug`; `am instrument -e class` per class below.

## Results

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | 630 passed, 0 failed; 631 after the rebase and with the fix; includes `DayReviewRulesTest`, `CoachToolsTest`, `PipNoticesTest`, `DiaryReportTest` |
| `:app:lintDebug` | no errors, on each SHA |
| `DayReviewTest`, `CoachDayReviewCardTest`, `CoachScreenTest` | 13, 3 and 26 passed, 0 failed; 13, 3 and 28 after the rebase; 13, 5 and 28 with the fix. One `CoachScreenTest` case first failed because the QA tool still held the emulator's automation service, and passed in a rerun of the class |
| `CoachEngineTest`, `CoachComposerTest`, `DiaryQueriesTest`, `PipObservationsScreenTest` | 35, 36, 6 and 8 passed, 0 failed, on the first SHA |

`DayReviewTest` ports the iOS suite: it exports the diary, reads it back, and undoes the skip in the imported copy.

- UX review: ship, nothing blocking. Its two findings are fixed: TalkBack hears the result of a skip and an undo, and Undo
  has a visible border.
- QA by hand on the emulator with a synthetic month: one blocking finding, fixed. After Undo the list's button lands where
  Undo was, so a double tap skipped the days again. A related double tap could show an error after the change had
  worked. Both have a test that failed on the old code (`aDoubleTapOnUndoDoesNotSkipAgain`,
  `repeatingAFinishedSkipOrUndoIsNotAnError`), and four double taps on each button by hand now act once.
- QA also exported the diary with days skipped and imported it as another diary; the card and its Undo still worked.
- Known, the same on iOS: a day counted by hand after the list was made is still skipped if it stays ticked. Known, not
  compared with main: in landscape without ChatGPT connected, the composer leaves little room for the card.

Screenshots: [android-coach-skip-days](android-coach-skip-days/).

## Blocked (owner)

- A live model choosing between showing the list and skipping at once.
- TalkBack by ear, and a physical phone.
