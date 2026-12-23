# Android: widgets, notifications and reports in the app language

Step 4, the last of M11.

## Source and environment
- **Source:** `d1b6703f8b08455be66008f721f16b6a552fe77e` (base `f16305fdd0bcd026ab36cce10d71787ada61f768`). The commit after it adds only this record.
- **Emulator:** AVD `Mivu_Lang`, Android 17, API 37, arm64-v8a, 1080 x 2400, phone in English. Synthetic data only.

## What changed
- Home widgets set their text, direction and Pip's side from Mivu's language, so a launcher in another language shows no other words.
- The PDF report is laid out right to left in Hebrew; its weight chart is not mirrored. Decimals use the language's sign, and meal
  times stay in one column whatever language a food name is in.
- A CSV file with non-ASCII text starts with a byte-order mark, so Excel reads it. Its dates and numbers stay machine-readable.
- Report file names are translated in Spanish and Russian. Hebrew keeps the English names, as iOS.
- Notifications and the shared weekly letter already followed the language after #244 and #245.

## Checks
- **Unit:** `:app:testDebugUnitTest` 643/643, with `DiaryReportTest` covering the byte-order mark. Lint has no errors.
- **Instrumented, on the source above:** `CaloriesWidgetTest`, `DiaryReportPdfTest` and `AppLanguageTest`, 21/21.
- **Instrumented, on `510f46c76fcec8b3de627b55e59b5fc41cbbbc27`:** those plus `MorningCheckInTest` and `MealNotificationTest`, 36 of 37 passed.
  `deniedNotificationPermissionExplainsTheOffSwitch` was skipped because permission was already granted.
- **On the launcher:** both widgets changed language within about a second, with Mivu in the background and after its process was killed.
- **By eye:** nine widget states in four languages, light and dark; two PDF pages and the shared letter in four languages.

## Reviews
- **UX:** fix first. Fixed: Pip covered a Spanish link, times moved beside Hebrew and Latin names, and Spanish and Russian report labels were too long.
- **QA:** failed on `510f46c7`: the launcher kept the bar filled from the old side after a language change. Fixed, and passed on the source above.
- **Ponytail:** ship.

## Not checked
- Android's widget picker and the launcher shortcuts follow the phone's language, not one picked for Mivu alone.
- At 200% text the wide widget cuts the bottom of its buttons in English too; that is not from this change.
- Other launchers, a phone set to Hebrew, TalkBack, and delivered notifications, which need a phone: `blocked`.
