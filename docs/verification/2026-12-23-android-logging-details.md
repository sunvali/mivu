# Android manual logging and diary details

Milestone M3 of the [Android catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md): the parts of
everyday logging and the Diary that iOS 1.12 has and Android did not.

## What changed

- **Manual entry.** An amount ruler with presets and a g / ml / serving / piece picker. Moving the ruler or switching the
  unit scales calories and nutrients live, with a summary under the amount. Up to 8 recent foods refill the form in one
  tap and keep where their values came from until a value is edited.
- **Typing an amount.** Tapping anywhere on the number selects all of it, so typing replaces it. Before, a tap on a digit
  put the cursor there and `250` typed into `100` could become `125000`. This is the shared ruler, so weight and setup
  gain it too.
- **Diary.** A date with two tracking days shows both. An entry for a past day returns to that day with "Saved on this
  phone", which goes away on another date.
- **Meal.** "Add note or photo" opens Coach quoting the meal. "Record history" lists the saved submissions and proposals.
- **Ask Pip** from a Diary day opens Coach at that day's conversation; "Log with Pip" only quotes the day, as on iOS.

The roadmap listed "Log meal" for a day and a correcting composer as gaps. Both exist on iOS only in its debug sample
mode, so neither was ported.

## Source and environment

- **Source:** `e17f505800a8b06e7533c79554b162b4be87c44a`, on `main` at `1cc88212`. The commit after it changes only docs.
- **Device:** emulator, Pixel 8 profile, Android 17 (API 37), arm64-v8a. Gradle with Android Studio's JBR.
- Synthetic diaries only.

## Checks

| Check | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | 496 tests, 0 failed |
| `./gradlew :app:lintDebug` | passed |
| Instrumented: `ManualNutritionScreenTest`, `MeasureRulerTest`, `MealDetailScreenTest`, `DiaryScreenTest`, `TodayScreenTest`, `DiaryQueriesTest`, `EditorsTest` | 83 tests, 0 failed |

New tests:
- `ManualNutritionDraftTest`: scaling from the ruler, unit switches, copied values and their source.
- `ManualNutritionScreenTest.amountPresetScalesNutritionAndRecentFoodRefills`
- `MeasureRulerTest.typingAfterATapAnywhereOnTheNumberReplacesIt`
- `DiaryQueriesTest.recentFoodsAreNewestSavedItemsOncePerName`
- `DiaryScreenTest.everyTrackingDayOfADateIsShown`, `DiaryScreenTest.manualEntryForADayShowsItsReceipt`
- `MealDetailScreenTest.addNoteQuotesTheMealInCoach`, `MealDetailScreenTest.recordHistoryListsSubmissionsAndTheirProposals`

By hand on the emulator: refilled a recent food, dragged the ruler, switched units, typed over the amount from its first
digit, saved an entry to 21 December from the Diary and opened the meal's record history. Looked at in light, dark and at
175% and 200% text.

![Manual entry with a recent food](android-logging-details/manual.png)
![Manual entry at 200% text](android-logging-details/manual-large.png)
![A past day after saving](android-logging-details/diary-receipt.png)
![Record history](android-logging-details/meal-history.png)

## Reviews

- **UX review** (of the commit before): one blocking finding, the "serving" unit cut off at 200% text. Fixed: units wrap
  at large text. Also fixed: Record history read as two cards, and "8.0 serving" now reads "8 serving".
- **QA pass** (same commit): one blocking finding, typing into the amount. Fixed as above. Kept: an amount over 100,000
  turns Save off without a message, as on iOS. QA did not reach the past-day entry or "Add note or photo"; the first was
  then checked by hand and the second is covered by its test.

## Not checked

- A physical phone: haptics on the ruler, and TalkBack by ear.
