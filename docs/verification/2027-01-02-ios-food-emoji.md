# Food emoji for foods logged without a photo (iOS)

Branch `feat/food-emoji`, rebased on `main` at `bc851f25`.

## What changed

- A meal without a photo shows one or two food emoji instead of the same fork and knife, on Today and Diary.
- Each food in a meal's details and in Coach's saved-food card shows its emoji. A meal row with a photo is unchanged.
- The usual-meal card on Today and the meal chips in Coach use the same picture; the small round chip shows one emoji.
- The emoji is found in the food's name on the phone, in English, Hebrew, Spanish and Russian. Nothing is stored, sent or exported.
- Nothing fits: a plate (🍽️). VoiceOver skips the picture.
- In meal details the calories moved under the name, beside the amount, to make room for the picture.
- At accessibility text sizes the meal rows keep the picture; the food rows and the Coach card leave it out to give the words room.

## How many foods get a fitting emoji

Each list was written without seeing the word table. "First pass" is the honest number for foods nobody tuned for;
the table was then corrected from the misses, so "now" is no longer an unseen result.

| List | Foods | First pass: neutral | First pass: wrong | Now: neutral | Now: wrong known |
| --- | --- | --- | --- | --- | --- |
| 1 | 152 | 13 | 1 | 5 | 0 |
| 2 | 150 | 10 | 5 (2 more arguable) | 7 | 0 |
| 3 | 300 | 23 | 6 | 12 | 0 |

List 1 is the everyday table in `FoodEmojiTests`: 147 fitting, 5 neutral (חלבה, חלווה, אפרסמון, Mole poblano, Холодец).
Wrong on the first pass: לחמניית המבורגר; Pineapple chunks in juice, Elote asado, עוגיית חמאה, חטיף תירס, Tostadas de tinga;
Honey mustard pretzels, Egg and cheese biscuit, Vanilla ice cream sandwich, Crema catalana, Grisines de aceite, Chili cheese dog.
Another 225 trap names (plant milk, eggplant, meat-free, alcohol-free and similar) are in the same test.

## Evidence

Source `905e7986bc6f60f65d3de0938e14ae6d407fe587`. Xcode 27.3 (27C47). Plain `xcodebuild`; synthetic foods only.

| Run | Device | Result |
| --- | --- | --- |
| FoodEmojiTests, MealTitleTests, CoachReceiptPresentationTests, QuickPromptsTests, SmokeUITests, FoodCheckUITests, DiaryAmountEditorUITests (`testFoodRowDeleteButtonRemovesOneFood`, `testExplicitTotalsAndUntouchedProteinSurviveSaveAndRelaunch`), PortionsUITests `testPortionScreensOpenInDarkHebrewAndLargeText`, CoachUITests `testRelogChipCopiesYesterdaysLunch` | iPhone 18 Pro, iOS 27.3 (`A0A614B8-4939-449D-A72E-7146EAA3E412`) | 62 tests, 0 failed, 0 skipped |
| `python3 scripts/ci/parity.py` | | passed |

By eye, with a temporary mixed-day fixture that is not in the branch, just before the rebase (only the small chip's picture changed after it): iPhone 18 Pro, iOS 27.3
(`A04A919E-12F8-4272-836B-D383EA24E27F`) in light, dark, accessibility-large text and Hebrew; iPhone Duo, iOS 27.3
(`8AF8B786-50F2-4D29-A444-5982DCDE394B`) closed and open.
After the rebase, with `--usual-meals-fixture`: the usual-meal card and the Coach chip on the same two simulators.

- UX review: ship, nothing blocking. It looked at the first version; its three layout findings (crowded food rows and Coach
  card at large text, squeezed names on the review card) were fixed afterwards and checked by eye. Its fourth, the
  fork and knife left in the Coach meal chip, is gone since the rebase.
- QA pass: add, rename, delete, photo rows and row labels worked on both simulators. The first verdict was **fail** for wrong
  pictures on unusual names (meat-free bacon, seaweed in Russian, "no bacon" notes and others). They are fixed and are now
  trap names in `FoodEmojiTests`. QA did not run a second time.

Not checked: VoiceOver by ear, a physical phone, the word lists by native speakers, a Duo on iOS 27.1.
