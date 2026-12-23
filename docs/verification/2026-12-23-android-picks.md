# Android Pip's picks

Port of iOS #204. Product source `@@SHA@@`, emulator `Mivu_LaneB` (Pixel 8, API 37), debug build, synthetic data only.

## What works

- Before a meal, Pip can answer with 2 to 4 options (`suggest_options`). Each card shows the dish, why it fits, estimated calories and macros,
  the gluten mark for a person with the Celiac or Gluten-free chip, and portions for a person on a portion plan.
- The app checks the options before it stores them. With a food check on, options without a check are refused, so an unknown never looks safe.
- "I had this", on the latest exchange only, asks Pip to log that option as an estimate.
- Picks stay on the Coach turn, so an iOS diary with picks survives a round trip.

## Not here yet

The "What to order?" chip belongs to the composer's quick prompts, which Android does not have. Typing or saying the question works.

## Tests

@@TESTS@@

## Reviews

- UX/UI: @@UX@@
- Senior QA: @@QA@@

## Blocked (owner)

- Real picks from a live ChatGPT account, and from a photo of a menu or fridge.
- TalkBack by ear, and a physical phone.
