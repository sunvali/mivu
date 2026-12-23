# Android: every sentence in the string catalog

Step 1 of M11: all English a person can read moved out of the code, with no visible change. Languages follow.

## Source and environment
- **Source:** `f3dbf96329f4e39e23c99e579e3b3143db4d6302` (base `db9e8a26`). The commit after it adds only this record.
- **Emulator:** AVD `Mivu_Lang`, Android 17, API 37, arm64-v8a, 1080 x 2400. Synthetic data only.

## What changed
- One `strings.xml` holds the app's text, including Coach's own lines, errors, notifications, widgets and reports.
- Numbers and dates shown on screen follow the app's language with the phone's region. English is unchanged.
- `scripts/ci/android_strings.py` runs in CI and rejects English left in Kotlin. On its first rebase it caught two new lines.

## Checks
- **Unit:** `:app:testDebugUnitTest` 640/640, with the English expectations unchanged. Lint has no errors; `HardcodedText` is now an error.
- **Instrumented:** 32 classes, 438 tests, 436 passed: Coach, on-device Coach, day review, share, stickers, reports, widget, Today, Diary, Progress, editors, meals, onboarding, Settings and Health Connect.
- **Two failures that are not from this change:** `CoachHistoryScreenTest.mealAskPipWithoutChatOpensLatest` and
  `ManualNutritionScreenTest.blankNutrientsReadUnknownAndNameErrorWaitsForLeaving` also fail on `1c6df1d2` on this emulator.
- **By eye:** 56 screens in English (light), and 46 in Android's accented test language (dark), where any plain English is text left
  in code. One was found, the Unit field when editing a food, which shows the stored unit; it is handled with the languages. That language breaks date patterns, so Diary and Progress were checked in English only.

## Visible differences in English
- Counts of one read "1 minute" and "1 weigh-in", not "1 minutes".
- "weigh in 3 more times to see your burn." now starts with a capital letter.
- An English phone with another region, such as South Africa, sees that region's number format, as on iOS.

## Reviews
- **UX:** ship. Notes for longer languages: the food row, the unit selector and the Progress tab label get tight.
- **QA:** pass, no regressions.
- **Ponytail:** ship. The check skips files whose text only the model or the diary reads; they are listed in the script.

## Not checked
Camera, sign-in and delivered notifications on a phone: `blocked`.
