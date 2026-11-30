# Portions (first tracking plan)

Design, 2026-11-30. Based on `main` at `3e792dc4`. iOS first; Android
follows later and is not part of this work. Screen mockups:
[2026-11-30-portions-tracking-mocks.html](2026-11-30-portions-tracking-mocks.html).

## Why

Many dietitians, in Israel especially, hand people a plan in **portions**
rather than grams: "6 carbs, 5 proteins and 3 fats a day", where two eggs
are one protein portion and a slice of bread is one carb portion. It is the
food exchange system. A person holding such a plan cannot follow it in an
app that only speaks calories and grams.

The owner wants Mivu to support it as an option a person can choose in
onboarding, in Settings, or by telling Coach, with ChatGPT helping them set
it up.

More ways of eating will follow (the owner named low-carb/keto, a
high-protein or custom split, a points score and intermittent fasting). So
portions is built as the first entry of a general "tracking plan", never as
a one-off.

## What the person experiences

A person who never turns this on sees no change anywhere, except one
renamed header in the food editor (see Fixing a count).

### Turning it on

Three ways, all the owner's decision:

1. **Onboarding.** The existing "Your daily targets" step gets a **Track in
   portions** switch, off by default. Off, the step looks as it does today.
   On, the three gram fields become three editable portion numbers and a
   button **I have a plan from my dietitian** appears under them (mockup 4).
   The line explaining what a portion is sits under the switch's title.
2. **Settings > Goals.** A new first section, **How you track**, lists
   "Calories and grams" and "Portions", each with a one-line description
   (mockup 5). This list is where later plans appear.
3. **Telling Pip.** "Track me in portions", "my dietitian gave me 6 carbs,
   5 proteins and 3 fats", or a photo of the plan. "Go back to grams" turns
   it off.

Switching off loses nothing: the gram targets were kept all along, and the
portion budget and sizes are kept for the next time.

### The budget and the sizes

- **Groups:** carb, protein and fat. Nothing else. Fruit counts as carb,
  milk and yogurt as protein, salad vegetables are free.
- **Budget:** one daily number per group. Per day only, never per meal. A
  group may be left without a number.
- **Default sizes:** one carb portion has 15 g of carbs (about a slice of
  bread), one protein portion 13 g of protein (about two eggs), one fat
  portion 5 g of fat (about a teaspoon of oil).
- **Sizes are adjustable** in Settings > Goals ("One portion has") and by
  telling Pip, because dietitians' lists differ. A size is between 0.1 and
  1000 grams.
- **Suggested budget:** when the switch is turned on and there is no budget
  yet, Mivu fills one that adds up to the person's calorie goal, rounded to
  the nearest half: 45% of the energy from carb portions, 40% from protein
  and 15% from fat, at the exchange lists' energy per portion (about 80 kcal
  for a carb portion, 140 for a protein portion, 45 for a fat portion at the
  default sizes). 1,800 kcal gives 10 carb, 5 protein and 6 fat. The person
  can overwrite every number. No extra ChatGPT call is made for this; in
  onboarding the calorie goal it uses is the one ChatGPT already tuned.
  Only without a calorie goal are the gram targets divided by the sizes.
- **Calories stay.** The calorie goal, its progress bar and the exercise
  credit are unchanged.

### How a food is counted

Like a dietitian's list, by food type and not by raw grams:

- Pip puts each food it logs into the group or groups a dietitian's list
  would: bread, rice, pasta, potato, corn, legumes, fruit and sweets are
  carb; meat, fish, eggs, cheese, milk, yogurt and tofu are protein; oil,
  butter, nuts, avocado and tahini are fat; salad vegetables, water and
  unsweetened coffee or tea are free. A mixed dish logged as one food
  (a pizza slice, hummus) counts in every group that is a real part of it.
- The number of portions is then worked out by Mivu: the food's grams of
  that group's nutrient divided by the person's portion size. Two eggs
  (about 13 g protein, group protein) are 1 protein and 0 fat, even though
  eggs contain fat.
- A food with **no group information** (logged before the mode was on, or
  typed in by hand) is counted from its grams in all three groups. Nothing
  is re-sent to ChatGPT to re-count old foods.
- Portions are shown rounded to the nearest half (1, 1½, 2). Totals are
  added up before rounding.

### Where it shows

Portions replace grams, for days whose plan is portions, in these places:

- **Today** (mockup 1): under the calorie figure, three tiles show portions
  used "of" the budget, a small bar, and what is left or over ("2 left",
  "½ over"). Each meal row gains a line such as "1 protein · 1 carb · 1 fat".
- **A meal** (mockup 2): the meal's totals show portions, and every food
  row shows a small pill with what it cost, or "Free".
- **Coach** (mockup 6): where Coach lists single foods, the same pills.
  After logging, Pip's reply says what the meal cost and what is left
  today, in one short line ("1 protein and 1 carb. 4 protein and 5 carb
  left today.").

**The quick switch** (the owner's request, added after the mockups): a
person in portions mode gets a two-button control, **Portions | Grams**,
above the tiles on Today (two full-size buttons, so it meets the 44-point
rule and grows with the text size). Grams shows the exact gram row Today has now.
The choice also applies to the meal screens, is remembered on the device,
and never changes the plan or the budget. Coach keeps speaking in portions.
A person not in portions mode never sees the control.

These stay in calories and grams: Progress charts and insights, widgets and
the Live Activity, exports, and the "More details" nutrient fields in the
food editor.

A day shows portions when the goal in effect on that day has a portions
plan. Days before the switch keep showing grams. A meal or Coach card from
another day never borrows today's plan: it shows portions only where that
day's own goal is at hand (today, or a day open in the Diary tab) and grams
otherwise.

### The dietitian's plan

Pip reads it, in Coach (the owner's decision; onboarding has no camera
step).

- The person sends a photo or types or pastes the plan. The buttons "I have
  a plan from my dietitian" (onboarding, after the targets are saved) and
  "Send my dietitian's plan to Pip" (Settings > Goals) open Coach with Pip
  asking for it.
- Pip replies with what it read: the daily budget per group and any portion
  sizes the plan defines. A plan split by meal is added up to a day. Pip
  names anything it could not read rather than guessing silently.
- **Nothing is saved until the person agrees.** The reply states the
  effect in one line ("Switches you to portions. Calories stay 1,800
  kcal.") and the person can accept, decline, or say what to change.
- Once accepted, the change shows the usual receipt and can be undone like
  any other goal change.
- A plan photo is not a meal: it must not create a meal, a meal photo, or
  a food entry.

### Fixing a count

- **Food editor** (mockup 3): when the day's plan is portions, a **Counts
  as** section shows four chips, Carb, Protein, Fat and Free. Any mix of
  the first three can be on; Free clears them. Below it a read-only
  "Counts for" line shows the result. A footer says "Counted by food type,
  not by grams."
- **Pip:** "count the cheese as protein only" does the same through Coach.
- The count itself is never typed in; it follows the amount eaten and the
  groups.
- The editor's existing section header **Portion** (meaning the amount
  eaten) is renamed **Amount eaten** for everyone, so "portion" has one
  meaning in the app.

## Goals

- A person with a dietitian's portion plan can follow it in Mivu and the
  numbers agree with their sheet for ordinary foods.
- Turning it on takes one switch, or one message or photo to Pip.
- Every way of changing it by hand also works through Coach, and the
  reverse.
- Adding the next plan later is a new entry and its own screens, with no
  rewrite of this one.

## Non-goals

- Per-meal budgets, and fixed meal slots.
- More groups (fruit, dairy, vegetables as their own budgets).
- Typing a portion count directly for a food.
- Portions in Progress, widgets, the Live Activity or exports.
- Re-counting older foods with ChatGPT.
- A camera or plan reader inside onboarding.
- Any other plan (keto, high-protein, points, fasting). Only the room for
  them.
- Android.

## Anti-goals

- A count that disagrees with the person's own list and cannot be fixed.
- Losing the gram targets, the budget or the sizes by switching back and
  forth.
- Anything that reads as medical or dosing guidance. Portions are a food
  count. Pip never relates them to insulin or medication, including for
  people with a diabetes chip.
- Pip inventing a clinical plan. It converts the person's existing targets
  or copies a plan the person provides, and changes goals only on an
  explicit request, as today.
- A missing or invalid group on a food blocking the food from being logged.
- A person without the mode paying for it: no extra prompt text, fields or
  screens beyond what Pip needs to turn it on when asked.

## Constraints

- AGENTS.md rules apply: analysis stays separate from meal calculations
  (Pip supplies groups, Mivu does the arithmetic), durable local capture,
  no stale data restored over deletions, tests first.
- Stored data stays backward compatible. Everything new is optional, so
  goals, foods, archives and backups written before this still load, and a
  day with no plan behaves exactly as today.
- Stored and model-facing values never localize (group names and plan
  kinds are fixed English identifiers). Everything a person reads goes
  through the string catalog in the four languages it carries (en, he, es,
  ru), with proper plural forms and right-to-left layout.
- Dynamic Type, VoiceOver, reduced motion and 44-point targets. The three
  tiles stack at accessibility sizes, each tile reads as one VoiceOver
  element ("Fat, 3 and a half of 3 portions, half over"), and "over" is
  never shown by colour alone.
- Coach history rules in AGENTS.md apply to any Coach change: bounded owner
  queries, no full `DiarySnapshot` rebuild, immutable accepted captures.
- The existing rule on `set_goals` ("only explicit user-requested target
  changes, never an inferred prescription") stays in force.

## How it is built

These are the builder's calls unless marked as the owner's.

**The plan lives on the dated goal.** `GoalRecord` gains one optional plan
value holding: its kind, the daily budget per group, and the size per
group. No plan means calories and grams, as today. Being on the dated goal
keeps history right when someone switches or changes a size ("changes
apply from today; earlier days keep their own plan"), and Coach's existing
goal tools, revisions and undo receipts carry it without a second
mechanism. The existing kcal and gram targets are never rewritten by the
plan.

**The plan carries forward.** Any new dated goal starts from the goal in
effect, plan included, and changes only what the edit names. Editing the
calorie goal in Settings, or a `set_goals` call that names only targets,
leaves the plan as it was; a goal created where none existed has no plan.
The reverse also holds: changing gram targets never re-suggests or alters
an existing budget. While "Portions" is selected, the Goals editor shows
energy and the portion fields and hides the gram fields, which keep their
stored values. No archive or schema version changes: the new fields are
optional, as `checks` and `estimatedBy` were.

**Room for later plans (the owner's request), without building them.** The
kind is a stored string, so a backup from a newer build with a kind this
build does not know still loads and reads as calories and grams. One list
of known kinds drives the "How you track" section. Later plans fit like
this: low-carb and high-protein are new kinds that only preset the
existing gram targets; a points score is a new kind with its own budget
and display, as portions is; fasting is about time, not amounts, so it
would sit beside the plan rather than inside it. No protocol, registry or
plug-in layer is added now: the next plan adds a kind, its fields and its
views.

**The group information is saved per food** as an optional list of groups
(`carb`, `protein`, `fat`). An empty list means free; a missing list means
"never grouped" and falls back to grams. This mirrors how food checks are
stored (`FoodItem.checks`).

**One small calculation** turns foods plus a plan into portions per group
(per food, per meal, per day) and into "left" against the budget. It is
pure and separate from analysis, so Today, meal screens, the Coach reply
line and Coach's own reads all use the same numbers. The nutrient per
group is the stored total: `carbs` for carb (there is no net-carb or fibre
field), `protein` for protein, `fat` for fat. A grouped food counts only
in its listed groups, each by its own nutrient: a pizza slice grouped carb
and fat costs its carb grams in carb and its fat grams in fat, and nothing
in protein. A food with an unknown nutrient contributes nothing for that
group, and the existing "some nutrients are unknown" notice covers it.

**Pip writes groups through the existing tools.** The food object used for
logging gains an optional groups field, and `edit_item` can replace a
food's groups. `set_goals` gains the plan (kind, budget, sizes) as a patch,
like its targets. A `set_goals` call with an unknown kind or a bad budget
or size is rejected like other bad arguments. A bad groups value on a food
is different: the food is still logged, without groups. In stored data, a
group name this build does not know is kept and ignored by the
calculation, so a newer backup still loads.

**One change, one receipt.** Accepting a plan is a single `set_goals` call
carrying kind, budget and sizes, so it is one receipt and one undo. In
onboarding the plan is part of the one goal the step already saves, not a
second revision.

**Pip is told only when needed.** When the goal in effect has a portions
plan, the request gets one extra developer message: the grouping rules
above, the person's sizes and budget, the reply line, the read-then-ask
rule for a plan, and the no-dosing rule. Without the plan, the request
gains only what Pip needs to turn it on when asked. This follows the food
check pattern.

**Asking before saving a read plan.** Use the smallest thing Coach already
has for confirming before a change. The card with "Use this plan" and "Not
now" in mockup 6 is the intent. Coach's only confirm today
(`ask_clarification` with kind `confirm`) is a fixed question about
removing one meal, so the first version asks in text and the person
answers in chat; the card can follow later. What is fixed:
Pip is told not to save before a yes, and the saved change is one undoable
receipt. The rule lives in Pip's instructions, as the explicit-request
rule for goals does today; the engine does not add a gate, because the
change is undoable.

**Edge rules (builder's calls, listed for the owner to veto):**

- Portions belong to the day's plan, not the profile: views read the goal
  in effect for that day.
- Groups set by hand in the editor stay when the food is renamed or its
  amount changes, and are copied with the food when a meal is logged
  again.
- A group that rounds to zero portions shows no pill for that group; a
  food whose groups are all empty shows "Free".
- With the mode on but no number for a group, its tile shows only what was
  used. A plan with no numbers at all still shows the three tiles.
- When the switch is turned on and a budget already exists from an earlier
  time, it is brought back rather than re-suggested.
- The suggested budget follows the calorie goal, not the gram targets
  (found during the build): portions count by food type, and a protein food
  brings its own fat, so dividing gram targets by portion sizes suggested
  about 2,200 kcal of food for a 1,540 kcal goal.
- Halves are shown with the half sign (1½), as in the mockups.
- Wording stays noun-free so it translates: "2 protein", "4 protein and 5
  carb left today", never "proteins".

## Left to the builder

- Type and field names, and the exact tool argument names.
- The final look of tiles, pills and chips, within the diary's existing
  type and colour roles (protein, carbs and fat colours already exist).
  Checked on real screenshots by the UX reviewer before the pull request.
- How the two "send my plan" buttons hand over to Coach, using what Coach
  already has for being opened with a prompt.
- How a non-food photo is kept from becoming a meal, using what Coach does
  today for photos that are not food.
- Whether the onboarding targets step needs to scroll with a pinned Save
  button at large text sizes.
- What Android does with the new fields in a restored backup. If it drops
  them, say so in the pull request; the Android port follows separately.

## Verification

- Focused unit tests, written first, for: the portion calculation (grouped,
  free, ungrouped fallback, half rounding, a changed size, an unknown
  nutrient); older goals and foods decoding without the new fields; the
  tool boundary (groups accepted, unknown group rejected, a bad group never
  blocking the food); `set_goals` with a plan patch and its undo; the
  onboarding switch saving the plan and leaving gram targets intact.
- UI tests for the Today tiles, the food editor's "Counts as", and the
  "How you track" switch in Goals.
- Run locally with XcodeBuildMCP; record the exact source SHA and result
  bundle. Only the tests this change needs.
- Before the pull request: the UX reviewer on real simulator screenshots
  (light, dark, Hebrew right-to-left, an accessibility text size) and the
  QA pass on a simulator, including a real plan photo read by Coach.
