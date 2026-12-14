# Pip's picks

Plan: [2026-12-11-pips-picks.md](../superpowers/plans/2026-12-11-pips-picks.md).
Behavior: [Coach chat behavior, Pip's picks](../development/coach-chat-behavior.md#pips-picks).
Branch `feat/pips-picks`, from `main` at `122bf772`.

## What changed

- Asked what to order, eat or cook, with or without a photo of a menu or a
  fridge, Coach calls a new read-only tool, `suggest_options`, with 2 to 4
  options. Nothing is saved to the diary.
- The options show as cards under Pip's reply: dish, "About N kcal", a one-line
  reason, grams or portion pills, and a gluten mark for a person who watches
  gluten. A line under the cards calls them estimates for a typical serving; a
  second line tells a person who watches gluten to ask the kitchen.
- **I had this**, on the latest exchange only, sends "I had <dish>" as a reply.
  Coach logs it through `log_food` as an estimate with a receipt and Undo.
- A **What to order?** chip fills the question and opens the camera.
- The options are stored on the Coach turn (`picks`), written when the turn
  completes, and bounded to 4 options in 4 KB.

## Evidence

- Tested source: `cce46350e035798c1d81ea0a3befa36118d5f030`. This record's own
  commit adds docs, screenshots and two Russian string values from the
  translation review; no test ran after it.
- Environment: macOS 27.0.1, Xcode 27.2 through the `xcodebuildmcp` CLI, scheme
  `Mivu`, test plan `Mivu`, a checkout-specific DerivedData folder. The Mac runs
  on US Eastern time.
- Simulators, both cloned for this branch: "Mivu pips-picks" (iPhone 17, iOS
  27.0) and "Mivu pips-picks Duo" (iPhone Duo, iOS 27.1).
- At `cce46350`, `MivuUITests/CoachPicksUITests`:
  - iPhone 17: 2 passed, 0 failed.
  - iPhone Duo closed: 1 passed, 0 failed, 1 skipped.
  - iPhone Duo open (Today beside Coach): 1 passed, 0 failed, 1 skipped.
  - The skipped test is the chip test. A two-chip row (the Duo closed or in
    split view) has no advice chip, by the existing rule, so the test skips
    itself there. A skip is not counted as a pass.
- At `91385e22`, the same tree before a test-only scroll fix and the jump to the
  latest exchange after **I had this**: `MivuTests/CoachPicksTests`,
  `MivuTests/QuickPromptsTests`, `MivuTests/CoachContextMessagesTests`,
  `MivuTests/CoachToolsFixtureTests` and `MivuUITests/CoachPicksUITests` on the
  iPhone 17: 38 passed, 0 failed. These unit suites were not run again at
  `cce46350`; the two commits differ in one line of `CoachView.swift`, the UI
  test and a doc.
- `python3 scripts/ci/smoke.py` on the iPhone 17 clone: passed in 60.66 s. It
  ran on the working tree one comment and the two changes above before
  `cce46350`.
- `MivuTests/CoachEngineTests`, a direct caller, ran earlier on the working
  tree with the test runner's time zone set to Asia/Jerusalem, together with
  the suites above and `CoachClarificationTests` and `CoachReplyTests`: 165
  passed, 3 failed. Two failures were assertions that pinned the leading rules
  message; they were updated and pass (`tailMessageCarriesPipsNotice` and
  `CoachContextMessagesTests` are in the runs above). The third,
  `requestedProgressRereadsFactsAfterSuspendedInference`, timed out waiting for
  a suspended test inference to start. This branch does not touch that code. It
  was not rerun and is not counted as passing.
- On US Eastern time the same `CoachEngineTests` run had four more failures in
  clock-dependent tests that also fail on `main` on this Mac
  (`unsolicitedModelTimestampCannotEstablishExactMealTime`,
  `progressQuestionKeepsGroundedProse`, `mealProseMayStateTheDaysNewTotal`,
  `progressAnswerUsesRequestedActualBudget`). They were not chased.
- `python3 scripts/ci/languages.py check`, `python3 scripts/ci/parity.py` and
  `python3 -m unittest discover -s scripts/ci -p 'test_*.py'`: passed.
- Failed first: nothing was seen to fail first. The tests were written before
  the code but could not compile without the new types, so no red run exists.
  The restart check in `CoachPicksUITests` was added after the bug it covers was
  found by hand.

## Reviews

- Plan review (one independent reviewer): two blocking findings, both resolved
  in the plan before any code. See the plan's review table.
- UX/UI review of the screenshots (one independent reviewer): ship after fixes,
  nothing blocking. Fixed: a person who watches gluten now always gets a mark on
  every card (before, only under Celiac); the estimate line moved under the
  cards, where a new reply lands; each **I had this** speaks its dish; the
  heading is a headline; the ask-the-kitchen line no longer breaks apart at
  large text. Not taken: making the chip lead the row (the existing rule keeps
  logging chips first), a "logged" state on the card (the buttons leave once the
  dish is logged), a non-breaking space in the shared grams text (it is the
  receipt card's text too).
- Senior QA on both simulators (one independent pass): pass with issues, nothing
  blocking. Fixed: a digit is allowed in a dish name ("12-inch pizza"). Noted,
  not changed: after an Undo the older cards have no button, so logging the dish
  again needs a typed message.
- Found while taking screenshots and fixed: **I had this** stayed disabled after
  a restart, because timeline rows are not redrawn when Coach stops working; and
  a tap on the first card left the new receipt off screen.
- Code review of the diff (Ponytail Review): no must-fix findings. One stale
  comment fixed.
- Translation review of the ten new strings in Hebrew, Spanish and Russian (one
  independent reader, against `docs/languages/`): Hebrew and Spanish unchanged;
  two Russian strings fixed (a plural agreement, and a spoken calorie phrase
  that needed no plural form).

## Screenshots

In [pips-picks/](pips-picks/). They were taken on the build just before
`cce46350`; nothing visible changed after them.

| File | Shows |
|---|---|
| `iphone-chip.png` | The chip row with **What to order?** (iPhone 17) |
| `iphone-picks.png` | The cards as a new reply lands |
| `iphone-celiac-top.png` | Celiac profile: question, reply, heading, first card |
| `iphone-celiac.png` | Celiac profile: marks and the ask-the-kitchen line |
| `iphone-celiac-dark.png` | The same in dark mode |
| `iphone-hebrew-celiac.png` | Hebrew, right to left (the dishes come from an English test fixture) |
| `iphone-portions.png` | A portions plan: pills instead of grams |
| `iphone-celiac-large-text.png` | Accessibility text size |
| `duo-closed-picks.png` | iPhone Duo closed |
| `duo-open-split-picks.png` | iPhone Duo open, Today beside Coach |
| `duo-open-upright-picks.png` | iPhone Duo open, upright, with the chip |
| `duo-open-upright-logged.png` | iPhone Duo open after **I had this** |

## Not verified

- No request reached ChatGPT. Every run used the app's offline test fixture, so
  how well the real model follows the new rules (when it calls the tool, the
  quality of its estimates, its gluten marks from a real menu photo) is
  untested. This needs a signed-in run by the owner.
- The real camera, and a physical iPhone or iPhone Duo.
- VoiceOver was checked through accessibility labels in the element tree, not
  by listening.
- No native speaker read the Hebrew, Spanish or Russian strings.
- Android: pending in `docs/parity.md`. Android ignores the new `picks` field,
  so a diary exported from Android does not carry the cards.
