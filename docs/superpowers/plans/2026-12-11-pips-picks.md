# Pip's picks

Source: `main` at `122bf772`. iOS only; Android is a parity row (`pending`).

## Goal

Before a meal, the person points the camera at a menu or the fridge, or just asks
"What should I order?". Pip answers with 2 to 4 options that fit what is left of
their day, shown as cards under the reply. **I had this** on a card logs that
option through the ordinary `log_food` path as an uncertain estimate.

Store pitch: "Point at any menu. Pip picks what fits your day."

## Non-goals

- No diary write by the new tool, no SQL schema change, no new archive table.
- No Android implementation, no change to `fixtures/coach/tools.json` (the shared
  base contract Android tests against).
- No on-device (Apple Intelligence) picks: that path only logs and corrects.
- No restaurant database, no saved favourites, no "logged" state on a card.
- No change to the reply number check (`CoachReplyCheck`).

## Design

### Tool: `suggest_options` (read-only, sent only by the iOS engine)

`CoachTools.declarations(checking:portions:picks:)` adds the tool only when
`picks` is true; only the engine passes it. With the default the declarations stay
byte-identical to the fixture, and the existing `checking: []` comparisons hold.

Arguments: `options`, an array of 2 to 4 objects:

| Field | Rule |
|---|---|
| `name` | 1 to 60 characters after trimming, one line, distinct within the call (a menu's own digits are kept) |
| `reason` | 1 to 120 characters, one line, **no number in it** (it is shown on the card and would bypass the number check) |
| `kcal` | number or null, 0 to 5000: one serving |
| `carbs`, `protein`, `fat` | number or null, 0 to 1000 |
| `checks` | only when a food check is active; parsed by the existing `CoachTools.checks`. When the person watches a subject (Celiac or Gluten-free) every option must carry a valid check for it, or the call is rejected |
| `groups` | only on a portions plan; parsed by the existing `CoachTools.groups` |

The encoded result is at most 4096 bytes. Anything else is `invalidArguments`,
which the engine already returns to the model as a correctable batch error.

The engine keeps the validated options for the turn (a later call in the same turn
replaces them) and returns `{"logged":false,"shown":true,"options":[…]}` as the
tool output. That output joins `toolOutputs`, so the numbers Pip repeats in prose
are grounded by the existing check with no change to it.

### Rules for the model

One static text, `CoachPicks.instruction`, joined to the stable rules in the
leading developer message, so the cacheable prefix stays stable and the pinned
request layout (rules, history, context) does not shift. It says: when to call the tool (asked what to order, eat
or choose before eating, with or without a photo of a menu, fridge or shelf), to
read `get_progress` for today and `get_preferences` first, to offer only what the
photo shows, that every number is an estimate for one typical serving, to set
`checks` by the food check rules and never call an option safe or gluten-free, to
set `groups` on a portions plan, to reply in one or two short lines without
listing the options again, and that a later "I had this" about one option is a
consumption statement: log it with `log_food` as 1 serving with that option's
numbers, checks and groups.

### Storage (the Coach chat history contract)

- `CoachTurn.picks: [CoachPick]?` is an optional field in the turn's JSON payload,
  written in the same `finishCoachTurn` mutation that completes the turn, exactly
  like `question` (and its `options`, PR #145). Missing on every other turn, so
  existing payloads and archives encode as before. Archives carry it because they
  carry the whole turn; Android's `SwiftJson` ignores unknown keys.
- It is immutable once the turn completes. `updateCoachTurn` takes `picks`, but a
  completed turn keeps the picks it already has when none are passed, and any
  other state clears them (a retry starts clean). So no caller that completes or
  re-completes a turn can drop them by leaving the argument out. Logging a pick is
  a new turn with its own receipt; the card never changes and holds no "logged"
  state.
- `CoachExchangeSummary.picks` comes from the turn payload the page query already
  decodes. No extra query, no linked record, no change to the 100-exchange window
  or its reservations, and no change to `linkedMealIDs`.
- `validateCoachTurnFields` bounds picks (at most 4, encoded at most 4096 bytes),
  so a restored archive cannot carry an unbounded card.
- Inference context: no new field. A turn with picks adds one compact line,
  `[picks name | kcal … carbs … protein … fat … | gluten may | groups …; …]`, to the
  line `CoachContext.Turn.receipts` already carries, bounded to 1 KB like the
  receipt line. It reaches the model in the history message and in `replyTo`, so
  both a tap and a typed "I had the salmon" find the numbers. Reasons are left out.
  Turns without picks encode nothing new.

### Cards

Under Pip's reply, in `turnActions`: a "Pip's picks" heading, then one card per
option: name, about-N-kcal, the reason, then grams of
carbs, protein and fat, or portion pills when today's plan is portions (the
existing `PortionPills` and `Portions.plan` day rule), then `FoodCheckMark` for
each check. A caption under the cards says the numbers are estimates for a
typical serving. When any card carries a mark, or the person has a watched diet
chip now, it adds: gluten marks are estimates, ask the kitchen how each dish is
made.

**I had this** (44 points minimum, spoken as "I had <name>") shows only on
the true latest exchange, the rule for every latest-only control. It sends
"I had <name>" as a reply to Pip's message, so the message reads on its own in
later history and `replyTo` gives the model the exact numbers. Older rows keep the
cards without the button.

VoiceOver: each card is one element (name, about N calories, reason, marks); the
button is its own element with a hint. Dynamic Type: the name and calories stack
at accessibility sizes.

### Chip

`QuickPrompt.Action.camera(String)`: fills the message and opens the Coach camera.
`ask.order`, titled "What to order?" (the 18-character chip rule), camera symbol,
fills "What should I order?". It is an advice chip, so it follows the pinned rule
that advice only takes the room logging chips leave: for a meal slot not logged
yet it comes first in the advice tail, ahead of "What should I eat?". Hidden when
`QuickPromptInput.canSuggest` is false, which the view sets for the Apple
Intelligence provider. Nothing is sent until the person taps Send.

Decisions taken without the owner: in a four-chip row the new chip takes the last
place that "What should I eat?" had when the weight chip shows; and in the
two-chip rows (Duo, short windows, very large text) no advice chip appears, as
today. The feature still works there by asking or attaching a photo.

### Strings

English, Hebrew, Spanish and Russian in `Localizable.xcstrings`, drafted from the
glossaries in `docs/languages/` and read by one reviewer agent with placeholders
filled in. Model-facing text and stored values stay English.

## Files

| File | Change |
|---|---|
| `ios/Mivu/Coach/CoachPicks.swift` (new) | `CoachPick`, argument validation, tool output, `instruction` |
| `ios/Mivu/Coach/CoachPicksView.swift` (new) | the cards |
| `ios/Mivu/Coach/CoachTools.swift` | schema (iOS engine only), `CoachCommand.suggest`, parse case |
| `ios/Mivu/Coach/CoachEngine.swift` | instruction message, `.suggest` output, picks on finish, history line |
| `ios/Mivu/Coach/CoachModels.swift`, `CoachTimelineModels.swift` | `picks` on turn, context turn and exchange summary |
| `ios/Mivu/Diary/DiaryStore.swift`, `DiaryDatabaseMutations.swift`, `DiaryDatabaseQueries.swift`, `DiaryDatabaseCoachContext.swift`, `DiaryModels.swift` | thread and bound `picks` |
| `ios/Mivu/Coach/QuickPrompts.swift`, `CoachView.swift` | chip, camera action, cards, hint |
| `ios/Mivu/Coach/CoachUITestInference.swift` | synthetic picks and the "I had this" log |
| `ios/Mivu/Localizable.xcstrings` | new strings, four languages |
| `docs/parity.md`, `docs/development/coach-chat-behavior.md`, `docs/verification/2026-12-11-pips-picks.md` | parity row, contract note, evidence |

## Tests (written first)

- `CoachPicksTests` (new): valid arguments parse; each bad shape is rejected
  (1 or 5 options, empty or long name, duplicate names, a number in the reason,
  out-of-range nutrient, wrong key, a missing check for a watched subject);
  the tool exists only in the iOS
  engine's declarations and the base declarations still match the fixture; an
  engine turn stores the picks on the turn, echoes them, and shows prose that
  repeats an echoed number; a picks-only turn writes no receipt and no meal; a
  later turn replying to the picks message has the picks line in `replyTo` and in
  its history message; an oversized `picks` payload fails
  `validateCoachTurnFields`; a completed turn keeps its picks when completed again
  without them, and a retry clears them.
- `QuickPromptsTests`: `ask.order` leads the advice tail for an unlogged slot, is
  absent after the slot is logged and when `canSuggest` is false, never displaces
  a logging chip, and its title fits the 18-character rule.
- `CoachPicksUITests` (new): asking shows the cards with the estimate caption and
  a 44-point **I had this** that still works after a restart; tapping it produces
  a saved-food receipt and the button leaves the older row; the chip fills the message and opens the camera.
- Run: these suites, `CoachToolsFixtureTests`, `CoachClarificationTests`,
  `CoachEngineTests`, `CoachContextMessagesTests`, `CoachReplyTests` (direct
  callers), `scripts/ci/smoke.py`, `languages.py check`, on a regular iPhone
  simulator and an iPhone Duo simulator (closed and open), both cloned for this
  branch. Failures are compared with `main` (the Mac runs on US Eastern time).

## Acceptance

1. "What should I order?" with or without a photo yields 2 to 4 cards; nothing is
   logged and the day's totals do not move.
2. Every number on a card is labelled an estimate; no text calls a dish safe; a
   gluten mark comes with the ask-the-kitchen line.
3. **I had this** logs one meal through `log_food`, with a normal receipt and Undo.
4. Cards survive relaunch, paging and export/restore unchanged; older rows show no
   button.
5. A portions plan shows portion pills instead of grams.
6. The chip is absent on Apple Intelligence; the base tool fixture is unchanged.
7. English, Hebrew, Spanish and Russian strings exist and `languages.py check`
   passes.

## Plan review

One independent reviewer (a planning agent, read-only, given the plan and the code
it touches) on 2026-12-11. Verdict: not ready as first written, two blocking
findings. Resolutions, all folded into the text above:

| Finding | Severity | Resolution |
|---|---|---|
| A dropped or missing gluten check leaves a neutral card for a person with celiac disease, and the ask-the-kitchen line only showed with a mark | blocking | Under a strict watch every option must carry a valid check or the call is rejected; the line shows whenever a mark or a watched chip exists. The rules tell the model a menu dish from an unknown kitchen is never `none` for a strict subject. `none` stays allowed for plain foods (a fridge), with the existing hedged label "No gluten expected" |
| `checking` is never nil in the engine, so gating on it would add the tool to every declaration and break the `checking: []` comparisons | blocking | An explicit `picks:` switch |
| `updateCoachTurn` would reset `picks` for every caller that leaves it out | should fix | A completed turn keeps its picks; other states clear them |
| A 4 KB picks array in the context could evict history | should fix | One 1 KB line on the existing receipts line; no new context field |
| A number in `name`, and a 100 000 nutrient cap | should fix | No number in `name` or `reason`; kcal to 5000 and grams to 1000. Check reasons are not drawn on the card |
| "What should I order?" is 20 characters; the chip rule is 18 | should fix | Title "What to order?"; the filled message keeps the full question |
| Send "I had <name>", not "I had this" | should fix | Done |
| The instruction must say a menu or fridge photo is not eaten food | nit | In the instruction |
| No guard against the tool beside a write or in replay-only mode | should fix | Not taken: the tool is read-only and order-independent, "I had a coffee, what should I order?" is a legitimate log plus picks, and a replayed turn only re-reads. It is already rejected beside `ask_clarification` |
| Cut the chip, the camera action and `canSuggest` | over-building | Not taken: the chip and hiding it on the on-device path are in the requested scope |
| Rename `picks` (a `picksRecord` flag exists on questions) | nit | Not taken: different type, and "picks" is the feature's name |

## Changes during implementation and review

- The instruction is joined to the leading stable-rules message, not sent as its
  own message: tests pin the request layout (rules, history, context).
- A digit is allowed in `name` again (QA: real menus say "12-inch pizza", "7 Up");
  the reason still may not carry a number.
- Every watched subject, not only a strict one, needs a check on every option (UX
  review: a card with no mark reads as fine to eat). The instruction also tells the
  model to leave out a dish that contains a strict subject unless asked.
- The estimate line moved under the cards, where a new reply lands, and the
  button speaks the dish name.
- **I had this** is not disabled while Coach works. Timeline rows are not redrawn
  when work ends, so a row first drawn during start-up work stayed disabled after a
  relaunch. Sending already refuses a second send in flight. The same staleness
  can affect the existing one-tap answer chips; that is left for its own change.
