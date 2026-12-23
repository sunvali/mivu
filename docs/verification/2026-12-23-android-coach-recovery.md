# Android Coach recovery, meal notifications and photo tiles

Recorded 2026-12-23. Milestone M2 of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md),
matched to iOS 1.12.0 (`84543375`). Synthetic data and scripted replies only.

- Source SHA tested: `1fdf586e97faae8469f11913fe1ea8ceee07f8dd` (branch `feat/android-coach-recovery`), then again after the
  rebase on `86072e23` as `29541e3ffdcfad2c93bccb4810dfd7e710f85e2a`, and after the rebase on `076f4ea8` as
  `7cf9cbc06917d47c8ef5527c476c02cf8d866f4c`; a docs-only commit follows.
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_LaneA` (emulator-5580, API 37).
- Commands: `./gradlew :app:testDebugUnitTest :app:lintDebug`; `am instrument -e class` per class below.

## Results

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | 494 passed, 0 failed; 499 after the first rebase, 526 after the second; includes `CoachMessageTest` |
| `:app:lintDebug` | no errors, after each rebase |
| `CoachRecoveryTest` | 16 of 16, again after each rebase |
| `MealNotificationTest` | 3 of 3, again after each rebase |
| `CoachComposerTest` | 31 of 31 after the first rebase, and 39 of 39 together with `PipObservationsScreenTest` after the second; before them `sendSavesTurnAndClearsDraft` timed out once in the full run on an overloaded Mac and passed three times alone |
| `CoachReplyFollowTest`, `CoachWorkerTest`, `CoachEngineTest` | 5, 15 and 29 passed, 0 failed |
| `CoachScreenTest`, `CoachCameraTest`, `ShareToCoachTest` | 25, 9 and 9 passed, 0 failed; one share test skipped (notification permission already granted) |


- Before the change, five of the first six `CoachRecoveryTest` cases failed on the same product code, so the faults were
  real on Android.
- By hand on the emulator: two photos wait in the field, the phone turns on its side, and the note field and camera stay
  in reach. Airplane mode, background and return left one saved message.
- UX review: ship, nothing blocking; its one layout finding (end padding of the tiles) is fixed.
- QA: one blocking finding, fixed and tested (`waitingPhotosNeverPushTheNoteOrCameraOffScreen`): at the largest text or on
  its side, waiting photos pushed the note field off screen. Two smaller ones are fixed too: the unasked retry now sees
  food logged on the failed message's own day after the day rolls over
  (`handLoggedFoodStopsTheRetryAfterTheDayRollsOver`; iOS still has this gap), and a second meal notification
  replaces the first meal screen.

Screenshots: [android-coach-recovery](android-coach-recovery/).

## iOS #220 and #221 checked on Android

| iOS fix | Android |
|---|---|
| One message's own failure stranded the queue | Real, fixed |
| Busy shown as offline; sign-in 5xx not retried | Real, fixed |
| Cut-off reply ended as needs retry; nothing resumed on return | Real, fixed |
| Newest failed message never retried by itself | Real, fixed |
| Missing or oversized read, or a stale batch, failed the whole message | Real, fixed |
| Reply saying "added" taken as a save claim | Not present (whole-word check) |
| Full window dropped seeks and Jump to latest; edges checked on both sides | Not present (replacement retires reads; index-based edges) |
| Failed link replayed; thumbnails decoded on the main thread | Not present |
| Camera shutter stayed locked after an error | Not present |
| Background task leases | iOS only |
| Stale recovery text after a successful Snap It (#221) | Not present: Pip's detail comes from the message's own failure |

## Different from iOS on purpose

- Every Android capture is a Coach message, so the meal notification follows the meals a message logged.
- Tiles are 88 dp, not 60 points: the 48 dp remove target must leave the photo's middle to Retake.
- The tile's long-press menu is not ported; a tap retakes and the badge removes.

## Blocked (owner)

- A live ChatGPT reply cut off and resumed, busy and usage-limit replies, and a label photo read by the live model.
- Notification delivery and the permission prompt on a physical phone; TalkBack on the tiles.
