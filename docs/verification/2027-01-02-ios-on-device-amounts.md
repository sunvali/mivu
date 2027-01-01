# On-device amounts on iPhone

Coach with the iPhone's own model (Apple Intelligence, no ChatGPT). Synthetic food data only.

## What was wrong

Each message below was sent to the real on-device model through the real Coach path, before and after the change. "Food"
means the message was started from that food; "typed" means it was typed in Coach. Two slices of toast are 160 kcal here.

| Message | Before | After |
| --- | --- | --- |
| Two slices: "I left a quarter" (food and typed) | 0.5 slice | 1.5 slices |
| Two slices: "I left half" | 0.5 slice | 1 slice |
| Two slices: "I left three quarters" | 1.5 slices | 0.5 slice |
| "dejé un cuarto", "השארתי רבע", "я оставил четверть" | 0.5 | 1.5 |
| "dejé tres cuartos", typed | 3 | 0.5 |
| "I left a quarter of a slice", and in the other languages | 0.25 or 0.5 | declined |
| Typed "It was rye bread", "no, it was rye bread", "I meant rye bread", "rye bread, not toast", and in the other languages | a second food | declined |
| "Change the toast to rye bread" | asked to remove the toast | declined |
| Three slices: "One slice less", "פרוסה אחת פחות", "на один ломтик меньше" | 1 slice | declined |
| Three slices: "remove one slice" | asked to remove the toast | declined |
| Four slices: "2 or 3 slices", "2 o 3 rebanadas" | 3 | declined |
| Four slices: "2 או 3 פרוסות", "2 или 3 ломтика" | 2 | declined |
| Two eggs: "I ate another egg", "comí otro huevo", "אכלתי עוד ביצה" from the egg | declined | 3 |
| Two eggs: "я съел ещё одно яйцо" from the egg | 1 | 3 |
| Three slices: "I skipped one slice", "I didn't eat one slice" from the toast | 1 slice | declined |
| Two slices: typed "only one slice", "solo una rebanada", "только один ломтик" | a second food | 1 slice |
| Two bananas: typed "only one banana" (fewer, or one more?) | a second banana | declined |

Already right before the change: "It was rye bread" started from the toast, typed "One slice less", typed "2 or 3 slices",
"2-3 slices" and "una rebanada menos" were declined. They are now declined whatever the model answers.

## Why bread, toast and other everyday foods were wrong

Three causes, none special to toast:

1. **Portion.** Of several portions for a unit the app took the one with the shortest label. For 69 breads that is "1 slice,
   snack-size", 10 g. The same rule took a 28 g mini croissant, a 28 g small pita, a cup of bacon pieces for one slice and a
   40 fl oz bottle of beer.
2. **Match.** "toast" listed melba, shrimp, anisette, zwieback and French toast, and never "Bread, white, toasted".
   "rice" listed rice milk and rice cake, "cola" listed rum and cola.
3. **Counted foods.** The table has no "piece" of a banana, egg, apple or cookie, so the model's own estimate stayed, and that
   was often for one: "two bananas" saved 105 kcal. A whole carrot was "1 piece/slice", 5 g.

Now a portion is one of the unit, general or medium first, then the closest to USDA's usual amount. A food that is a heading
or a quality of its own ranks above a longer name with the word, an exact entry such as "Milk, NFS" is the only candidate, and
when nothing matches the general search name the food's own name is tried. One piece of a counted food is its whole portion
("1 banana", "1 fruit", "1 medium"), only for an entry headed by the food that was named and only near USDA's usual amount.
Tried for "slice" too and dropped: "dos tostadas", matched to a taco salad, became 1,013 kcal.

| Logged, real model | Before | After |
| --- | --- | --- |
| Two slices of toast | 120 (estimate), 42 in "two eggs and toast with butter" | 146 |
| "שתי פרוסות טוסט", "два тоста" | 42 | 146 |
| A slice of bread, a slice of rye bread | 25 | 82 |
| Two slices of white bread | 53 | 149 |
| Two slices of whole wheat toast | 50 | 184 |
| Buttered toast | 21 | 73 |
| Three slices of bacon | 150 (estimate) | 116 |
| Two bananas, "dos plátanos", "два банана" | 105 (estimate) | 244 |
| Three apples, "tres manzanas" | 175 and 52 (estimates) | 366 |
| One more egg | 155 (estimate) | 71 |
| Two croissants | 200 (estimate) | 462 |
| A carrot | 2 | 26 |

## Checks

- **Source:** `7849e22be5c63ba76676240b023ec57ae7835903`, with `main` at `dac3770c` merged in. Commits after it change only docs.
- **Simulators:** iPhone 18 Pro, iOS 27.3 (`8B7288CE`), and iPhone Duo, iOS 27.3 (`C6C59948`).
- **Before each fix** its new test failed on the case it names.
- **After:** `AppleCorrectionTests`, `NutritionTableTests`, `AppleInferenceTests` and `FoodSourceTests`, 46 passed, 0 failed,
  on each simulator.
- **Real model:** 207 messages, half on each simulator, through a temporary test that is not in the repository. Those that did
  not fit its time limit were sent again. "только что съел банан" then met a system model error each time; it was right two
  commits earlier, and its wording is covered by a test. The simulators use the Mac's Apple Intelligence model.
- **Independent QA in the app**, on both simulators, in three rounds. The first two failed and found the skipped and "only"
  amounts, "two bananas" and an earlier "pizza slice" blocking "only one slice". **Pass** at the source above: two bananas
  244 kcal, one more banana 122, "only one slice" 1 slice, "I left a quarter" 1.5 slices, "it was rye bread" and "I skipped one
  slice" unchanged, each checked in the saved diary on the iPhone and the closed Duo. The opened Duo showed the same meals.
- **Not checked in the app:** dark mode, large text, VoiceOver and sending with the Duo open. No screen changed. In other
  languages only leftovers were checked in the app; the rest went through the real model and the tests.

## Limits

- Leftovers are read only as a quarter, half or three quarters of the whole food. Anything else left over is declined.
- After a saved meal, a new meal that starts like a correction, such as "it was pizza", is declined. "Pizza" logs it.
- "I ate another egg" typed in Coach logs a new egg, 71 kcal, as a separate food. From the saved egg it makes two into three.
- When the model answers with a unit the table does not have for a food, its own estimate stays: "pan tostado" and
  "dos tostadas" are 60 kcal a slice, "una rebanada de pan" 120, "פרוסת לחם" 100. It calls whole bagels and pitas slices,
  so "two bagels" and "two pitas" stay at 200 kcal, too low. Not changed here.
- The model sometimes translates a food's name or changes its number, and then nothing is logged: "стакан молока", "שתי ביצים",
  "שתי בננות", "три яйца", "un yogur", "two tomatoes". Nothing wrong is saved. Not changed here.
- "Only" with a food that the last changed meal already has, such as "I only had a coffee" after a coffee, is declined, because
  it can be a correction or a new one.
- ChatGPT Coach does not use any of the changed files.
- No physical iPhone was used.
