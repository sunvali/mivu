# On-device corrections

Coach with the iPhone's own model (Apple Intelligence, no ChatGPT).

## What was wrong

"Ask Pip about toast" opened Coach on the right food, but the on-device path ignored which food was tapped. "2 slices of
toast are about 160 kcal" was read as a new meal and logged a second toast. The reply also landed off screen, because
Coach stayed on the older message it had opened.

## What changed

- A fix started from a food changes that food's amount or calories, removes it, or says it can't. It never logs another.
- A correction typed without tapping a food follows the same rules once a saved food is named. When it could mean two
  foods, names another food than the tapped one, or is about an earlier meal, it is declined.
- The card of a removed food shows its meal instead of "Record unavailable".
- Sending always shows the newest message.
- A question such as "Calories left?" gets today's recorded numbers from the app, or says a calorie target is needed.
- Suggestions and offers the on-device model can't act on are hidden.
- With either model, an edit's reply names only the food that changed, and its calories when only those changed.
- Tablespoons and teaspoons convert to each other and to millilitres, also when a unit is edited by hand.

## Source and environment

- **Source:** `d6ca4f72a50fcfc542f986f01c12a5c30ebedbe0`, on `main` at `f26d2226`. The commits after it change only docs.
- **Simulators:** iPhone 18 Pro, iOS 27.0 (`6D4352DE`), and iPhone Duo, iOS 27.1 (`27E372AE`). Synthetic diary only.

## Checks

| Check | Result |
| --- | --- |
| 14 related suites on the Duo, `74f820c1` | 260 tests, 0 failed |
| 8 suites on the Duo, final source, for the one-line card change after it | 178 tests, 0 failed |
| `scripts/ci/languages.py check` | passed |
| `scripts/ci/smoke.py`, iPhone, 2026-12-23, before the update to this `main` | passed in 101 s after restarting the simulator. The run before it failed at line 18 (the photo screen did not open within 3 s), and the unit runner then hung |
| `scripts/ci/smoke.py`, Duo closed, 2026-12-23 | **failed** at `SmokeUITests.swift:31`, a tab button is not tappable; untouched `main` at `0c91479e` fails at the same line |

By hand with the real on-device model, starting from "Two eggs and toast with butter" (287 kcal). The first table is from
2026-12-23. The second repeats the main steps on 2026-12-26 at `74f820c1`, after `main` changed the receipt cards.

| Message | iPhone | Duo |
| --- | --- | --- |
| Toast: "2 slices of toast are about 160 kcal" | 43 → 160 kcal, three foods | same, closed |
| Butter: "it was only one teaspoon" | 104 → 35 kcal | same, closed |
| Toast: "it was rye bread" | declined, nothing changed | same, closed |
| Toast: "delete it" | removed | not run |
| After logging eggs, toast and a banana: "make it three eggs" | 2 → 3 pieces, 225 kcal | same, closed |
| "Calories left?" | today's total (no goal set) | same, closed and open |

| Typed in Coach, 2026-12-26 | iPhone | Duo, closed |
| --- | --- | --- |
| "make it three eggs" | 287 → 357 kcal | same |
| "delete the butter" | "Removed butter.", 253 kcal; the older card marks it Removed | same |
| "calories left?" | 253 kcal, and to set a target | same |

## Reviews

- **UX review:** ship, nothing blocking. Its wording points were taken: a removal names the food, the decline says what
  Apple Intelligence can do, and "Calories left?" without a target says so.
- **QA pass:** found that "make it three eggs" was refused when eggs were saved in pieces. Fixed: a counted food is its own unit
  (`aCountedFoodCanBeItsOwnUnit`), checked with the real model in four languages and again by hand on both simulators.
  Keep on the remove question no longer answers in English only. Fixes from a tapped food never logged a second one.

- **Final code review:** found six ways a correction could change the wrong food or number, such as "the calories are
  wrong, I only had 1 slice" saving 1 kcal, or "delete the chicken" picking one of two chicken dishes. All are now
  declined, each with a test that failed first.

## Limits

- "I left a quarter" sets the food to a quarter instead of three quarters. "I ate another egg" is declined.
- "It was rye bread" typed without tapping a food still logs a new food; from the food it is declined.
- The first estimate is unchanged: "toast" still matches a 5 g zwieback slice, so two slices start at 43 kcal.
- Hebrew, Spanish and Russian messages were tried against the model, not typed in the app.
- On the closed Duo a tall reply card pushes the sentence above it under the header. The new values stay visible.
- No physical iPhone was used.
