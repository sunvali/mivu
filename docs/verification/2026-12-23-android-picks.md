# Android Pip's picks

Port of iOS #204. Product source `ff5c7dbd95cb707685cb0d880ce437d49b9e75a5` (on `main` at `11616104`), emulator `Mivu_LaneB` (Pixel 8, API 37), debug build, synthetic data only.

## What works

- Before a meal, Pip can answer with 2 to 4 options (`suggest_options`). Each card shows the dish, why it fits, estimated calories and macros,
  the gluten mark for a person with the Celiac or Gluten-free chip, and portions for a person on a portion plan.
- The app checks the options before it stores them. With a food check on, options without a check are refused, so an unknown never looks safe.
- "I had this", on the latest exchange only, asks Pip to log that option as an estimate.
- Picks stay on the Coach turn, so an iOS diary with picks survives a round trip.

## Not here yet

The "What to order?" chip belongs to the composer's quick prompts, which Android does not have. Typing or saying the question works.

## Tests

- Unit: `./gradlew :app:testDebugUnitTest`: 575 tests, 0 failed. Lint: 0 errors. Run at `508a965e61664215189257bac16aa544495c585f`, before the last fix (three lines in `CoachScreen.kt`).
- Emulator, only the classes this change touches: `CoachScreenTest` 26/26 at the product source, `CoachEngineTest` 35/35 before the last fix. No other emulator class was run.

## Reviews

- UX/UI: the screenshots in `android-picks/` (light, dark, font scale 2.0): ship, nothing blocking. Taken from its suggestions: the ask-the-kitchen line has its
  own icon, which grows with the text, and TalkBack says "log this food". Kept as on iOS: at 2.0 a nutrient can wrap away from its number.
- Senior QA: pass with two bugs. (1) After "I had this" the list stayed where it was, so the tap looked ignored: fixed, the list now goes to the new message
  (`picksShowAsEstimatesAndIHadThisAsksCoachToLogOne` failed before the fix). (2) Cards made before the Celiac chip was turned on carry no marks, only the
  ask-the-kitchen line: kept, iOS does the same. Checked by hand on the emulator: a double tap sends one message, a typed draft survives, cards survive a relaunch,
  and the Portions/Grams switch changes the cards. Not checked by hand: a failed turn, retry, export and import (tests only), landscape and fold.

## Blocked (owner)

- Real picks from a live ChatGPT account, and from a photo of a menu or fridge.
- TalkBack by ear, and a physical phone.
