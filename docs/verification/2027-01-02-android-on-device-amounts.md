# On-device amounts on Android

Coach with the phone's own model (Gemini Nano, no ChatGPT). Synthetic food data only. Brings Android to the result of the
[iPhone record](2027-01-02-ios-on-device-amounts.md).

**The real Gemini Nano did not run.** An emulator has no Gemini Nano, so every model reply here is scripted, using the
readings measured on iPhone and other likely misreadings. What the real model answers stays `blocked` until a supported phone.

## What was wrong

"Food" means the message was started from that food; "typed" means it was typed in Coach.

| Message | Before | After |
| --- | --- | --- |
| "two slices of toast", searched as bread or toast | 43 kcal (the scripted estimate), or a 9 g slice | 146.5 kcal |
| A slice of white bread in the food table | 10 g "snack-size" | 28 g |
| "two bananas", also dos plátanos, שתי בננות, два банана | 105 kcal, the estimate for one | 244.4 kcal |
| "two bagels" (read as slices or bagels) | 200 kcal estimate, or the 46 g "Bagel Thin" | 554.4 kcal |
| One pita | no portion, so the estimate | 57 g, 156 kcal |
| "I skipped one slice" (food) | 1 slice | declined |
| "I skipped one slice" (typed) | logged a pizza slice | declined |
| "only one slice", solo una rebanada, רק פרוסה אחת, только один ломтик (typed) | logged another food | 1 slice |
| "only one banana" with two saved (fewer, or one more?) | logged a second banana | declined |
| Two eggs: "I ate another egg" (food), and in the other languages | declined, or 1 in Russian | 3 |
| "I ate another egg" (typed) | 155 kcal estimate | one egg, 71.5 kcal |
| "no, it was rye bread", "rye bread, not toast", and in the other languages (typed) | logged a second food | declined |
| "change the toast to rye bread" (food, read as remove) | asked to remove the toast | declined |
| "I left a quarter of the toast", "I didn't eat a quarter", "оставила половину" (food) | declined or a wrong total | the share eaten |
| "I left a quarter" (typed, read as a meal) | no change | the share eaten |
| "I skipped the second slice of toast", "no comí la segunda tostada", "не съел второй тост" (typed) | logged toast again | declined |
| Two slices: "I had another half slice", and in the other languages (food) | 0.5 slice | 2.5 |
| "another 50 kcal" and in the other languages | 50 kcal in total | declined |
| "I ate three quarters", read as 3 | 3 slices | declined |

"It was rye bread", "one slice less" and "2 or 3 slices" already worked and still do.

## Causes

The same three as on iPhone: the portion with the shortest label was taken, the search ranked "Melba toast" and "Rice milk"
above the plain food and never met "toasted", and the table has no "piece" of a counted food. Corrections trusted the model's
reading where the wording says otherwise.

Android goes further than iPhone in two small places: whole bagels and pitas that the model calls slices count as whole ones
when the person did not say "slice", and slice and piece words in Hebrew, Spanish and Russian find the table's portions.

## Checks

- **Source:** `8a9df917d59a6677f82cc2354c5825294babf53f`. Commits after it change only docs.
- **Before the fix** each new test failed on the case it names.
- **JVM:** `OnDeviceCorrectionTest` 16, `OnDeviceInferenceTest` 35, `NutritionWordsTest` 1, `GeminiNanoTest` 3,
  `ChatGPTConnectionTest` 43 and `CoachProviderTest` 14: 112 passed, 0 failed.
- **Emulator:** two disposable read-only copies of `Mivu_API37` (Android 17, API 37). `NutritionTableTest` 8 and
  `OnDeviceCoachTest` 17, which use the bundled table and the real diary: 25 passed, 0 failed.
- **In the app**, installed on the emulator: it opens, a 146 kcal meal added by hand is saved and still there after a restart,
  and nothing crashed. Coach could not be used in the app itself, because the emulator has no Gemini Nano.
- **ChatGPT Coach** uses none of the changed files.
- **Independent QA**, scripted replies, four rounds. The first three failed and found "only one glass of wine" changing the saved
  juice, "one more thing, I had 3 slices" saving 5, "another half slice" saving a half, and ordinary messages such as "skipped
  breakfast for a coffee" declined. Each got a test that failed first. **Pass** at the source above.
- **UX review:** skipped, no screen or text changed.

## Limits

- The real Gemini Nano and a physical phone were not tried.
- When the model finds no match in the food table, or answers with a unit the table does not have, its own estimate stays.
- For "egg" the table offers creamed and deviled eggs beside the whole egg, so the right number depends on the model's pick.
- After a saved meal, a new meal that starts like a correction, such as "it was pizza", is declined, as on iPhone.
  "Pizza" logs it.
- "I ate one more" and "another half", with no food or unit named, are declined.
- "I threw out the pizza", "I didn't eat a single cookie", "I didn't eat the whole pizza" and "пропустила сегодня свой кофе" typed
  in Coach still log the food if the model reads them as a meal, as before.
- Skipped food next to eaten food in one message ("skipped lunch but had a banana") relies on the model to list only what was eaten.
