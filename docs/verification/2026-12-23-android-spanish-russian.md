# Android: Spanish and Russian

Step 3 of M11. The app's screens and Coach speak Spanish and Russian. Widgets and reports follow.

## Source and environment
- **Source:** `97f0e245b54dcbdba2ef7efcf09478f7d727f3bb`, before the rebase onto `main` `b9b353ccf44de60968fff1276d51a54ce2c240ac`. That rebase drops only the Hebrew commits already merged in #245.
- **Emulator:** AVD `Mivu_Lang`, Android 17, API 37, arm64-v8a, 1080 x 2400. Synthetic data only.

## What changed
- Text is copied from the approved iOS wording. Lines iOS does not have wait for a [native reader](../languages/android-review.md), with the Hebrew ones.
- Outside English a saved unit agrees with its number: "2 piece" reads "2 piezas". The stored unit does not change.
- Rulers show the language's decimal sign and accept both "," and ".". The saved number is the same.
- Longer words get room: titles shrink before they break inside a word, and rows wrap instead of cutting the value.

## Checks
- **Unit:** `:app:testDebugUnitTest` 642/642. Lint has no errors.
- **Instrumented:** 140 tests, 138 passed, across `AppLanguageTest`, `CoachComposerTest`, `TodayScreenTest`, `MorningCheckInTest`,
  `OnboardingScreenTest`, `EditorsTest`, `ProgressScreenTest` and `ManualNutritionScreenTest`.
  `ManualNutritionScreenTest.blankNutrientsReadUnknownAndNameErrorWaitsForLeaving` also fails on main here.
  `OnboardingScreenTest.changedAnswersSendAFreshRequest` timed out once; its class then passed alone twice, 32/32.
- **English:** main screens compared pixel by pixel with main before the review fixes. Only clocks, scroll positions and the App language row differed.
- **By eye:** the main screens in both languages at 100% and 200% text, Spanish and Russian in dark.

## Reviews
- **UX:** fix first. Fixed: clipped problem buttons and a cut day chip in Coach at 200% text, a setup page that did not look scrollable,
  left-aligned wrapped button labels, a crowded week label and a lost date arrow. Left: a Russian food note wraps to five lines, and
  "сбросить 2 кг" starts lowercase as on iOS.
- **QA:** pass on `cf88840054af41ec6760a2ae03792416728a0fe2`, 145 of 146 tests with the same known failure. One small bug, a "." in the empty ruler, is fixed.
- **Ponytail:** ship.

## Not checked
- TalkBack in either language, landscape, foldables and Coach replies from a real account.
- An unsaved weight goes back to the saved one if the app language changes while its editor is open.
- Camera, voice, sign-in and delivered notifications need a phone: `blocked`.
