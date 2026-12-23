# Android: Pip's notices and weekly letter

Milestone M9a of the Android catch-up plan: iOS #196 (notices) and #205 (weekly letter) on Android.

## Source and environment
- **Source:** `fbfe5e5e0be35d7aecb917abb6207ffb8c0d8bcc` (base `1cc88212`), then rebased onto `86072e23` as `6415b8e564615efe453c3e1ccc90526d6cd0a6db`; the only conflict was both sides adding strings. The checks below ran before the rebase unless they say otherwise. The commit after it adds only this record, its pictures and the parity rows.
- **Emulator:** AVD `Mivu_LaneD`, Android 17, API 37, arm64-v8a. Gradle with Android Studio's JBR.
- **Data:** synthetic diaries only (`PipObservationFixture`, 21 days).

## What it does
- **Notice.** One observation a day, from at least 14 logged days, in the morning check-in and in Pip's Coach bubble until the first meal. Its offer goes to Coach under one ID, so a retry cannot send it twice. With too few days Pip stays quiet.
- **Letter.** About the last full Monday-to-Sunday week with at least 4 logged days. It is a row in the morning check-in on the first day it shows, a card on Progress until opened, then a row under More.
- **Shared picture.** 1224 px wide on every phone, in light colours. It leaves out weight, protein and tips.
- **Switch.** Settings › Pip's observations turns both off at once.

## Checks
- **Unit:** `PipNoticesTest` 16/16, `WeeklyLetterTest` 10/10, `PipLineTest` 7/7, `ProgressInsightsTest` 32/32.
- **Instrumented:** `PipObservationsScreenTest` 8/8, `PipObservationsTest` 14/14, `MorningCheckInTest` 13/13.
- **`ProgressScreenTest`: 8/9.** `weightLedgerPagesAndEdits` timed out waiting for the weight ledger. It is intermittent and was there before this change: on this emulator, in the same busy half hour, unchanged `main` (`1cc88212`) passed it 3 of 5 times and this branch 5 of 11. The change does not touch that screen. The cause is not known.
- **On the parent commit `cae4fcb0` only:** `CoachEngineTest` 27/27, `CoachWorkerTest` 15/15, and `CoachComposerTest`, where `failedRetakeKeepsOldPhoto` failed once and passed on the rerun (known as flaky on `main`). The later commit does not touch Coach.
- **Lint:** 0 errors. **Release build:** builds.
- **By hand:** letter open through a rotation and back; share sheet shows the picture and the Play link (nothing sent); dark theme; font size 2.0.

## Pictures
In [android-pip-observations](android-pip-observations): the morning row, Progress card, letter, dark and large text, share sheet, the shared picture, the notice at font size 2.0. `coach.png` and `offer.png` come from a test host with a pretend connected account.

## Reviews
- **UX:** fix first, on one TalkBack problem found by reading the code (the Progress card and its words read as two items). Fixed and covered by a test. Also fixed: the share sheet had no picture preview, a failed share could crash, large text hid Pip beside his notice, and the offer's press area hugged its words. Left as is: at font size 2.0 the letter row shows no Pip, as on iOS.
- **QA:** pass, with one small bug: a rotation closed the open letter. Fixed and covered by a test.
- **Ponytail review:** nothing left to fix.

## Not covered
- **Blocked, owner:** Pip's reply to an offer from a live account; sharing the letter from a physical phone; hearing it with TalkBack.
- **Later:** the half-logged notice and the welcome-back offer need Coach's `skip_days` (parity row `coach-skip-days`).
