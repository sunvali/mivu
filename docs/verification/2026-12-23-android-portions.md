# Android portions tracking

Port of iOS #202. Product source `@@SHA@@`, emulator `Mivu_LaneB` (Pixel 8, API 37), debug build, synthetic data only.

## What works

- Portions are chosen in setup ("Track in portions"), in Settings › Goals ("How you track") or by telling Pip. The goal keeps its gram
  targets; switching off keeps the budget and sizes.
- Pip tags each food with the groups it counts in. The app divides the food's grams by the portion sizes, and Pip reads what is left after
  each log.
- Today and Diary show three tiles with what is left or over, and a Portions | Grams switch. Meal rows, the meal screen and Coach cards show
  what each food cost. A day before the switch to portions stays in grams.
- The food editor's "Counts as" corrects a food by hand; Pip can do the same with `edit_item`. "Portion" is now "Amount eaten", as on iOS.
- "Send my dietitian's plan to Pip" (Goals) and "I have a plan from my dietitian" (setup) save, then open Coach with an unsent message.

## Tests

@@TESTS@@

## Reviews

- UX/UI: @@UX@@
- Senior QA: @@QA@@

## Blocked (owner)

- Grouping, and reading a dietitian's plan from a photo, with a live ChatGPT account.
- TalkBack by ear, and a physical phone.
