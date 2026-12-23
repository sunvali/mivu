# Android reliability fixes from iOS #218 and #219

iOS fixed a set of flaws in #218 and #219. Each was looked for in the Android code; only the real ones were changed.

## Found and fixed

| Flaw on Android | Now | Test |
| --- | --- | --- |
| On the night clocks change, a time just before or after the day cutoff could count for the wrong day, because hours were subtracted from the instant | The waking day follows the local clock | `DiaryDaysTest.wakingDateFollowsTheLocalClockAcrossDaylightSavingChanges` |
| "Yesterday" in Coach's instructions used the same subtraction | The calendar day before | same |
| The first chat after midnight, before the cutoff, could join the wrong day | It starts the waking day; an explicit "yesterday" stays yesterday once today has started | `CoachWritesTest.firstChatAfterMidnightStartsTheWakingDay`, `CoachWritesTest.yesterdayNamedAfterMidnightStaysYesterdayOnceTodayStarted` |
| After more than 256 offline changes a diary could no longer prove it came from its own older copy, so a restore was refused | The history keeps spaced anchors besides the newest entries | `DiaryRestoreTest.longOfflineHistoryStillProvesDescent`, `DiaryDatabaseTest.lineageKeepsItsAnchorsAndTheNewestEntries` |
| A day with only a pending meal showed 0 kcal on Today and in the morning recap | A dash until it is known | `TodayViewModelTest.pendingMealKeepsTheTotalUnknown` |
| Leaving setup's targets while ChatGPT was answering still applied the late answer | Going back drops it, and Pip rests | `OnboardingScreenTest.leavingTheTargetsDropsTheAnswerOnItsWay` |
| Pip could keep an old hug or curl after leaving the screen, stay tilted after a glance and nod, or blink through a change of face | Each ends cleanly | `PipIdleSchedulerTest.resetForgetsTheCurl`, `PipMotionTest.glanceNodReturnsToLevel`, `PipMotionTest.faceChangeEndsAnInFlightBlink` |

## Looked for and not present

- The workout editor's removed-row crash: the Android form state is immutable.
- A goal's load failure shown as a save failure: already separate messages.
- The Move meal list replacing earlier pages, and one damaged diary hiding the others.
- Leftovers from an interrupted import or restore: both are already swept.

A manual entry left open across a switch of profile is handled with profiles, which Android does not have yet.

## Source and environment

- **Source:** `7acfa1fbd4bf41d1c4ecaa4df90c2363e282698f`, on `main` at `62fc1c1e`. The commit after it changes only docs.
- **Device:** emulator, Pixel 8 profile, Android 17 (API 37), arm64-v8a. Gradle with Android Studio's JBR.
- Synthetic diaries only.

## Checks

| Check | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | 531 tests, 0 failed |
| `./gradlew :app:lintDebug` | passed |
| Instrumented: `TodayScreenTest`, `MorningCheckInTest`, `CoachWritesTest`, `DiaryDaysTest` | 61 tests, 0 failed |
| Instrumented, before the rebase onto this `main`: `OnboardingScreenTest`, `DiaryDatabaseTest`, `ArchiveRoundTripTest` | 0 failed |

Only the classes that cover the changed code ran on the emulator, not the whole instrumented suite.

By hand on the emulator: a day with only a pending meal, in light and dark.

## Reviews

- **UX review:** one blocking finding, the dash was not spoken by TalkBack. Fixed: it says "Unknown" on Today, the macros and
  the morning recap.
- **QA pass** (on the commit before that fix): passed, no blocking bug. It added and deleted meals around a pending one,
  stepped back and forth through setup, had an archive with a since-deleted meal refused, and watched Pip across tabs.
  Kept, all as on iOS: an empty day reads 0 on Today and a dash in the Diary, a goal without meals says "Not estimated
  yet", and only the latest restore's anchor is kept.

## Not checked

- A real clock change or a night with a real phone; the tests use fixed instants in zones that change their clocks.
