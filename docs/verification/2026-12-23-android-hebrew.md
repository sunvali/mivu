# Android: Hebrew, right to left

Step 2 of M11. The app's screens and Coach speak Hebrew. Spanish, Russian, widgets and reports follow.

## Source and environment
- **Source:** `e174bb130f503d4f0c04017cee1d5100c07249c6` (base `eeb088d01edadf3cfd2aec154dc0249a763bab05`). The commit after it adds only this record.
- **Emulator:** AVD `Mivu_Lang`, Android 17, API 37, arm64-v8a, 1080 x 2400. Synthetic data only.

## What changed
- Hebrew text is copied from the approved iOS wording; 189 lines had none and wait for a [native reader](../languages/android-review.md).
- Settings has an App language row. On Android 13 and later it opens Android's language page for Mivu, before that the phone's.
- Food names, messages and replies read in their own direction in any app language. Charts and Pip are not mirrored.
- Changing language rewords open screens and renames existing notification channels. Stored records keep their values.

## Checks
- **Unit:** `:app:testDebugUnitTest` 642/642. Lint has no errors.
- **Instrumented, on `4ef6f737`:** 459 tests, 457 passed. `CoachHistoryScreenTest.mealAskPipWithoutChatOpensLatest` and
  `ManualNutritionScreenTest.blankNutrientsReadUnknownAndNameErrorWaitsForLeaving` also fail on main here.
  `OnboardingScreenTest.unhealthyTargetBlocksContinue` timed out once and passed alone.
- **Instrumented, on the source above:** 113 tests passed across `AppLanguageTest`, `CoachComposerTest`, `CoachScreenTest`, `DiaryScreenTest`,
  `ProgressScreenTest` and `TodayScreenTest`. Three first failed because the emulator had animations off and a test keyboard selected.
- **English:** 56 screens compared pixel by pixel with main before the review fixes; only clocks and scroll positions differed.
- **Hebrew by eye:** the main screens in light, dark and at 200% text.

## Reviews
- **UX:** fix first, nothing blocking. Fixed: Pip looked away from the figures on Today and in Coach, a closed section's arrow
  pointed backwards, and two lists were squeezed at 200% text. Left as on iOS: "2 יחידה" for a saved "piece".
- **QA:** pass, no bugs. A language change returns a paged range to its latest dates.
- **Ponytail:** ship.

## Not checked
TalkBack in Hebrew, the morning reminder's channel, rotation, and Android 12's phone-wide language. Camera, voice, sign-in and
delivered notifications need a phone: `blocked`.
