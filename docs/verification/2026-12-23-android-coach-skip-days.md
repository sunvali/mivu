# Android: skipping missed and half-logged days with Coach

Recorded 2026-12-23. Milestone M13 of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md),
matched to iOS 1.12.0 (`84543375`; iOS #216). Behavior:
[Skipping missed and half-logged days](../development/coach-chat-behavior.md#skipping-missed-and-half-logged-days).
Synthetic data and scripted replies only.

- Source SHA tested: `@SHA@` (branch `feat/android-coach-skip-days`, on `@BASE@`); a docs-only commit follows.
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_LaneA` (emulator-5580, API 37).
- Commands: `./gradlew :app:testDebugUnitTest :app:lintDebug`; `am instrument -e class` per class below.

## Results

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | @UNIT@; includes `DayReviewRulesTest`, `CoachToolsTest`, `PipNoticesTest`, `DiaryReportTest` |
| `:app:lintDebug` | @LINT@ |
@TESTS@

`DayReviewTest` ports the iOS suite: it exports the diary, reads it back, and undoes the skip in the imported copy.

@REVIEWS@

Screenshots: [android-coach-skip-days](android-coach-skip-days/).

## Blocked (owner)

- A live model choosing between showing the list and skipping at once.
- TalkBack by ear, and a physical phone.
