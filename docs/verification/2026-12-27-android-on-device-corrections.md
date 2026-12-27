# Android on-device corrections

Coach with the phone's own model (Gemini Nano, no ChatGPT).

## What was wrong

"Ask Pip" on a saved food opened Coach quoting that food, but Android's on-device path ignored which food was quoted.
"2 slices of toast are about 160 kcal" was read as a new meal and logged a second toast. Typing "make it three eggs" or
"delete the butter" also failed to edit or remove the saved food, and sending from an older quoted message could leave
the reply off screen.

## What changed

- A fix started from a food changes that food's amount or calories, removes it, or declines without touching the diary.
  It never logs another food.
- A correction typed without quoting a food follows the same rules once a saved food in today's latest meal is named
  unambiguously. When it could match two foods, names a different food than the quoted one, or refers to an earlier
  meal, it is declined and nothing changes.
- A confirmation reply (`Remove` / `Keep` and its Hebrew, Spanish and Russian buttons) on a quoted meal acts on that
  meal or keeps it without re-logging.
- A question such as "Calories left?" answers with today's recorded calories (and remaining/over amount when a target is
  set), or says a calorie target is needed.
- Suggestions and offers Gemini Nano cannot act on are hidden (Today's Pip offer card, Coach composer offer chip, and
  unsupported quick prompts).
- With either model, an edit reply names only the changed food, shows `before → now kcal` when only calories changed,
  and a removal reply names the removed food (`Removed <food>.`).
- A removed food's card shows its meal instead of "Record unavailable", earlier cards mark the food `Removed`, and Undo
  restores it.
- Sending in Coach cancels any active seek, jumps back to the newest message, and keeps the reply visible on screen.
- Tablespoons and teaspoons convert with each other and millilitres in manual and Coach edits.
- New and updated user-facing copy is in English, Hebrew, Spanish and Russian.
- ChatGPT Coach behavior is unchanged.

## Source and environment

- **Source:** `9a481f8b87c22205ebdde9bb3eb682adf904fec6` (branched from `main` at `d871e92e`). The commit after it
  changes only this verification record.
- **Emulator:** `Mivu_API37` (Android 17, API 37). Synthetic food data only.
- **On-device model:** The real Gemini Nano model was **not tried**. The emulator has no on-device Gemini Nano model
  available, so all automated tests and screenshots used the fake `OnDeviceModel`.

## Checks

| Check | Command | Result |
| --- | --- | --- |
| 10 focused JVM unit suites (`9a481f8b`) | `./android/gradlew -p android :app:testDebugUnitTest --tests "com.yakov103.mivu.diary.DiaryUnitConversionTest" --tests "com.yakov103.mivu.analysis.OnDeviceCorrectionTest" --tests "com.yakov103.mivu.analysis.OnDeviceInferenceTest" --tests "com.yakov103.mivu.analysis.GeminiNanoTest" --tests "com.yakov103.mivu.coach.CoachReplyLinesTest" --tests "com.yakov103.mivu.coach.CoachReplyCheckTest" --tests "com.yakov103.mivu.ui.coach.QuickPromptsTest" --tests "com.yakov103.mivu.ui.coach.CoachReceiptPresentationTest" --tests "com.yakov103.mivu.connection.ChatGPTConnectionTest" --tests "com.yakov103.mivu.connection.CoachProviderTest"` | 130 tests, 0 failed (`DiaryUnitConversionTest` 1, `OnDeviceCorrectionTest` 9, `OnDeviceInferenceTest` 23, `GeminiNanoTest` 3, `CoachReplyLinesTest` 2, `CoachReplyCheckTest` 14, `QuickPromptsTest` 10, `CoachReceiptPresentationTest` 11, `ChatGPTConnectionTest` 43, `CoachProviderTest` 14) |
| `OnDeviceCoachTest` on `Mivu_API37` (`9a481f8b`) | `adb -s emulator-5554 shell am instrument -w -e class com.yakov103.mivu.coach.OnDeviceCoachTest com.yakov103.mivu.test/androidx.test.runner.AndroidJUnitRunner` | 13 tests, 0 failed |
| Full JVM unit suite and lint (pre-push at `adfc42da`; re-run on push of `9a481f8b`) | `./android/gradlew -p android :app:testDebugUnitTest :app:lintDebug` | 667 tests across 78 classes at `adfc42da` (668 with `amountReductionsAndChoicesAreDeclinedInAllLanguagesWhileNormalPhrasesStillWork`), 0 failed; `:app:lintDebug` passed |
| Focused instrumented tests on `Mivu_API37` (`adfc42da`; UI and non-correction code unchanged at `9a481f8b`) | `adb -s emulator-5554 shell am instrument -w -r -e class com.yakov103.mivu.coach.OnDeviceCoachTest,com.yakov103.mivu.coach.CoachSummaryLinesTest,com.yakov103.mivu.diary.MealEditsTest,com.yakov103.mivu.coach.CoachEngineTest,com.yakov103.mivu.ui.coach.CoachScreenTest#sendingFromAnOlderMessageShowsTheNewOne,com.yakov103.mivu.ui.coach.CoachScreenTest#removedFoodCardShowsMealAndUndoRestoresIt,com.yakov103.mivu.ui.coach.CoachScreenTest#replyWhileBrowsingKeepsPositionWithin2dp,com.yakov103.mivu.ui.coach.CoachComposerTest#onDeviceFootnoteExplainsTheLimits,com.yakov103.mivu.ui.coach.CoachComposerTest#onDeviceHidesPipOfferChip,com.yakov103.mivu.ui.coach.CoachComposerTest#connectedFootnoteShowsManageUsage com.yakov103.mivu.test/androidx.test.runner.AndroidJUnitRunner` | 75 tests, 0 failed (`OnDeviceCoachTest` 13, `CoachSummaryLinesTest` 11, `MealEditsTest` 10, `CoachEngineTest` 35, `CoachScreenTest` 3, `CoachComposerTest` 3) |
| Screenshot capture on `Mivu_API37` (`adfc42da`) | `adb -s emulator-5554 shell am instrument -w -e shots 1 -e class com.yakov103.mivu.ui.coach.OnDeviceCorrectionShots com.yakov103.mivu.test/androidx.test.runner.AndroidJUnitRunner` | 4 tests, 0 failed |
| CI script checks | `python3 -m unittest discover -s scripts/ci -p 'test_*.py'`, `python3 scripts/ci/languages.py check`, `python3 scripts/ci/android_strings.py`, `python3 scripts/ci/parity.py` | 96 tests, 0 failed; all script checks passed |

## Screenshots

Captured on `Mivu_API37` with the fake on-device model and synthetic diary data:

- Light mode, removal card with earlier card showing `Removed`, Undo, and filtered on-device prompt:
  `docs/verification/android-on-device-corrections/on-device-light-removal.png`
- Light mode, declined Ask Pip quote (`it was rye bread`) and `"Calories left?"` without a target:
  `docs/verification/android-on-device-corrections/on-device-light-question.png`
- Dark mode, same Coach conversation and on-device footnote:
  `docs/verification/android-on-device-corrections/on-device-dark.png`
- Hebrew RTL, same Coach conversation, declined quote, and `"כמה קלוריות נשארו?"`:
  `docs/verification/android-on-device-corrections/on-device-hebrew.png`

## Review

An independent code review focused on wrong-food and wrong-number failure modes caught several edge cases that were
reproduced with failing unit tests first and fixed in `adfc42da`:

- Edit intent on a quoted plain message, empty diary, negated food (`no butter`), or bare unknown food (`delete the
  banana`) previously fell through to logging; all are now declined.
- Partial word overlap against a food in today's latest meal (`delete the chicken soup` when latest meal had `Chicken
  salad` and an earlier meal had `Chicken soup`), single-item fallback when the user named another food (`the yogurt was
  150 kcal`), and Hebrew/Russian inflected other-food mentions are now declined.
- Ask Pip prefix stripping is anchored to the four Ask Pip prefixes so colon text like `Egg per piece: 80 kcal` is not
  stripped, and `:160 kcal` without a trailing space is handled.
- Calorie deltas (`-50 kcal`, `add 50 kcal`, `50 kcal less`, `200 kcal too high`), questions (`is toast 160 kcal?`),
  per-serving rates (`80 kcal a slice`, `/ 100g`, `לפרוסה`, `на 100 г`), multi-calorie messages (`change 43 kcal to
  160`), incompatible or ungrounded units, and ungrounded decimals/quantities (`a lot`, `I ate more toast`, `half of the
  slices`) are declined instead of saving a wrong number.
- `CoachViewModel.sendJob()` cancels any active seek both before and after capture and clears highlight state so a send
  always lands on the newest reply.

A follow-up PR review caught amount reductions (`one slice less`, `1 less`, `take one off`, `remove one slice`) and
choices of two amounts (`2 or 3 slices`, `2-3 slices`) when no calorie word was present. Both are now declined in
English, Hebrew, Spanish and Russian regardless of the model reading (`9a481f8b`), while direct totals, additions, and
full-food removals continue to work.

## Limits and observations

- **Real Gemini Nano not tested:** `Mivu_API37` reports Gemini Nano unavailable, so live on-device model outputs and
  prompt adherence remain `blocked` until tested on a supported physical Android phone.
- **Out of scope (matches iOS):** `"It was rye bread"` typed without quoting a food still logs a new food (quoting the
  food declines it); `"I left a quarter"` sets the amount to a quarter instead of three quarters; initial `"toast"`
  lookup estimate is unchanged.
- **Observed while testing Hebrew logging:** `NutritionTable.words` in `OnDeviceInference` does not strip the Hebrew
  conjunction prefix `ו` or plural `-ים`, so a phrase like `"שתי ביצים וטוסט עם חמאה"` drops ungrounded tokens if the
  model returns singular `"ביצה"`/`"טוסט"`. Left unchanged as it is outside correction handling.
- **Emulator IME flake:** Running the full `CoachScreenTest` class on API 37 hit an unrelated soft-keyboard wait timeout
  in `newestReplyStaysAboveTheKeyboard` before the targeted tests were run individually (`3/3` targeted `CoachScreenTest`
  methods passed).
