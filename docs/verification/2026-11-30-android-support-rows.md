# Android Settings support rows

Send feedback, Share Mivu and Rate Mivu, ported from iOS #173/#175, #190 and #165. Branch `feat/android-support-rows`, from `main` at `3e792dc4`.

## What changed

- **Send feedback**: Settings › Support › Send feedback opens a form (Bug, Idea, Question; message; optional reply email; the app and device details that are sent, with "Your diary is never included."). It POSTs the iOS JSON body to `https://reports.mivuapp.com/feedback` and counts only HTTP 204 as sent. A failed send keeps the text and offers Try Again and "Send by email instead" (prefilled draft to support@mivuapp.com, without the reply address); with no email app the address can be copied or shared. A Coach turn that needs a retry offers "Report this problem" in Pip's bubble and in the turn row; it opens the form with Bug selected and a `coach_*` code.
- **Share Mivu**: opens the share sheet (`ACTION_SEND`, `text/plain`) with the iOS invite and the Play Store link with `referrer=utm_source%3Dshare`.
- **Rate Mivu and the prompt**: `RatingRule` is the iOS rule (3 logged days; then once per version, after 30 days or 7 more logged days). `loggedDayCount` is the iOS query. After a saved meal (composer, manual entry, Coach send), `RatingEffect` waits 1 s and, when the app is resumed, the activity window has focus (no dialog or sheet), Today or Coach shows, Coach is neither sending nor replying and it is not sample mode, records the ask and calls Play In-App Review (`review-ktx` 2.0.2) through `requestReview`, which defaults to nothing so tests never reach Play. "Rate Mivu" opens `market://details?id=com.yakov103.mivu`, else the https listing.
- New text is English only.

## Evidence

- Source: `7d0f16e746b2b41d25d4275f50a8bcf804491485` (this record's own commit changes docs only).
- Environment: macOS, Android Studio JBR, `emulator-5560` (AVD Mivu_Parity_3, `google/sdk_gphone64_arm64/emu64a:17/CE2A.260420.051.A2`, API level 37, arm64).
- Unit: `./gradlew :app:testDebugUnitTest`: 422 tests, 1 failed, the known `CoachToolsTest.declarationsMatchIosGolden` (fails on main, fixed on another branch). New and passing: `FeedbackTest` (15 tests incl. JSON shape, limits, 204-only), `MivuInviteTest`, `RatingRuleTest`.
- Lint: `./gradlew :app:lintDebug`: 0 errors. Release: `./gradlew :app:assembleRelease` succeeded with R8 (no extra keep rules).
- Compose/instrumented, each `ANDROID_SERIAL=emulator-5560 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<class>`:
  - `FeedbackScreenTest` 6/6, `SupportRowsTest` 4/4, `RatingStoreTest` 1/1, `ProgressQueriesTest` 9/9, `CoachScreenTest` 23/23 (includes `needsRetryRowOffersReportThisProblem`).
  - `CoachComposerTest` 29 tests: passed 29/29 once (with `needsRetryBubbleOffersReportThisProblemOnly`, `waitingForNetworkIsNotAProblemToReport`); in three later runs 1 to 2 other send tests timed out (`sendSavesTurnAndClearsDraft`, `committedSendWithClearedCacheCountsAsSent`, `failedSendThenRemovedPhotoStillSendsOnce`), different ones each run. On main without these changes one run also failed a different test (`failedRetakeKeepsOldPhoto`). Treated as flaky; not counted as passing.
- Tests were written before their code; the first form-logic run failed to compile before the code existed. The `RatingEffect` wiring (event to Play call) has no automated test.
- Screenshots (emulator-5560): `docs/verification/android-support/feedback-form-light.png`, `feedback-form-dark.png`, `feedback-form-font2-light.png` (font scale 2.0), `settings-support-light.png`.

## Blocked

- A report sent from a real device to the live worker, and the worker's `/feedback` route accepting these fields: blocked, owner.
- The Play In-App Review sheet and the `market://` link: blocked, owner (needs a build installed from Play; Play decides whether the sheet shows).
- The shared text in WhatsApp and Messages on a device: blocked, owner.
- Play Data safety answers and `https://mivuapp.com/privacy/android` mentioning Send feedback: owner task (draft in `docs/development/play-submission.md`).
- Not ported: the Coach rule sentence about feedback (another branch edits `CoachEngine.STABLE_RULES`).

## Review round (2026-11-30)

Source `5eb22b706d96abf5f76a9aad8ce34fe1cf453d6a`, emulator `Mivu_Parity_3` (Android 17, API 37).

- Unit: `./gradlew :app:testDebugUnitTest`: 422 tests, 1 failed (`CoachToolsTest.declarationsMatchIosGolden`, failing on main, fixed by the Coach contract change). Lint: 0 errors. `FeedbackScreenTest` 6/6, `SupportRowsTest` 4/4.
- Senior QA on the emulator: pass, four minor issues. One real report was sent ("QA test from the Android emulator, please ignore.") and the worker answered 204. Checked: empty, over-limit and invalid-email input, the offline failure, the email fallback with and without an email app, the keyboard, landscape, dark theme and font scale 2.0, Share Mivu and Rate Mivu with and without the Play Store. `CoachComposerTest` 29/29 in that run.
- UX/UI review of the QA screenshots: ship after fixes. Fixed here: "Your diary is never included." comes first under its heading, "Try again" casing, and the Android share icon. Kept as on iOS: the row order, the invite text and the character counter.
- Code review: no blocking findings. Fixed here: the rating check no longer skips while Coach is replying; a delivered report clears its draft when the form closes mid-send.
- Known and left: the form forgets the chosen type on rotation (the message is kept), and Rate Mivu does nothing when the phone has neither the Play Store nor a browser.

## Rerun after rebase (2026-12-16)

Rebased on main `e4d037cbc93b3170dc224403bf9f9a82502bd285` (the Coach contract commits it was stacked on
merged as #201); source `117fdc9f7d14178ca0268467512182a5b678f745`. macOS arm64, Android Studio JBR,
emulator 37.2.12, AVD `Mivu_API37` (Pixel 8, API 37.0 Google Play arm64).
- `./gradlew :app:testDebugUnitTest`: 450 tests, 0 failed.
- Instrumented: `FeedbackScreenTest` 6/6, `SupportRowsTest` 4/4, `RatingStoreTest` 1/1, `CoachScreenTest` 25/25,
  `CoachComposerTest` 29/29 (no timeouts in this run).
- Rebased again on main `64e226b0f4eba8a45a7e72e0be039df628dc08ab` (after #208, ChatGPT plan not eligible); one import
  conflict in `MivuApp.kt` kept both imports. Source `5b1a61b5eabfae6fdaa76b20d31fb925b175735e`:
  unit 478 tests, 0 failed; `FeedbackScreenTest` 6/6, `SupportRowsTest` 4/4, `RatingStoreTest` 1/1,
  `ConnectionScreenTest` 19/19 after `settingsRowShowsConnectionValue` scrolls to the disclaimer (the new Support rows
  push it below the fold).
