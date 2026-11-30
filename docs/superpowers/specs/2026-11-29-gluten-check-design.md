# Gluten check (first food check)

Design, 2026-11-29. Based on `main` at `e0ff2c89` (iOS 1.9.1 plus Pip
notices). iOS first; Android follows later and is not part of this work.

## Why

People with celiac disease or a gluten-free diet have to judge every food
they eat. Mivu already knows what they ate and already holds a
**Gluten-free** chip from onboarding, but does nothing with it. The owner
wants Mivu to say, for each logged food, whether it contains gluten.

More allergies will follow soon (nuts, lactose and others). So gluten is
built as the first entry of a general "food check", never as a one-off.

One risk shapes the design: for a person with celiac, a wrong "no gluten"
is worse than no answer. A photo or a food name cannot prove a food is
gluten-free.

## What the person experiences

### Turning it on

Two chips, both the owner's decision:

| Chip | Who | Strictness |
| --- | --- | --- |
| **Celiac** (new) | Medical need | Strict: hidden sources and shared fryers count |
| **Gluten-free** (exists) | Preference | Only clear gluten is marked |

Three ways to turn a chip on or off:

1. Onboarding, on the existing "How you eat" chips (Celiac is added there).
2. **Settings > Preferences**, where the same chips become editable. Today
   they can only be changed with "Redo setup with Pip".
3. Telling Pip: "I have celiac" or "I'm gluten-free now" turns the matching
   chip on at once and Pip says so in one line ("Got it, I'll check your
   food for gluten from now on."). "Stop checking gluten" turns it off.
   Pip does not ask first.

A person with neither chip sees no change anywhere. Pip only learns how to
turn a chip on when they ask.

### The mark

Every food Pip logs for a person with a chip gets a small, quiet mark:

| Result | When |
| --- | --- |
| **Contains gluten** | Clear gluten: bread, pasta, beer, a label listing wheat |
| **May contain gluten** | Celiac chip only: soy sauce, oats, fries from a shared fryer, sauces, unknown restaurant dishes |
| **No gluten expected** | Nothing suggests gluten |

With the Gluten-free chip, a food that might hide gluten (a sauce, fried
food, an unknown restaurant dish) gets no mark at all, rather than "No
gluten expected".

Mivu never says "safe". It says "gluten-free" only when it read those
words on a package in the photo; that still shows as "No gluten expected",
with the label named in the reason.

The mark shows wherever the food is listed after logging: the meal card in
Coach and the meal details screen. It is saved with the food, so it is
still there in history.

Tapping a mark opens a short sheet with:

- the saved reason, one sentence ("Soy sauce is usually made with wheat.");
- the standing note that Mivu cannot prove a food is gluten-free;
- the three results as one-tap choices, so the person can set the mark
  themselves without opening the chat;
- a **Not right? Tell Pip** button, which opens Coach on that food through
  the existing Ask Pip flow.

### Pip's reply

Pip adds one short sentence to the reply only when a logged food is marked
**Contains gluten**. "May contain" and "No gluten expected" are marks only. Pip
never asks a gluten question after a meal and never blocks logging for it.

When the person asks before eating ("can I eat this?", a menu photo), Pip
takes the chip into account in the answer, as it already does with
preferences.

### No spam: the careful-person rule

Many people with these chips eat gluten-free bread and pasta every day and
just type "bread". The owner's decision:

- **Both chips learn first** (owner's decision, changed after the App Store
  review flagged assuming from day one as the top risk): Pip marks plain
  bread as **Contains gluten** until the person says once that they eat
  gluten-free versions, or sets that food's mark by hand. From then on that
  food is **No gluten expected**, reason "Assumed your gluten-free version."
  Only a food they named in words gets this; a food known only from a photo
  never does.
- Pip remembers a stated habit as a line in their saved preferences (the
  existing free-text field, visible and editable in Settings).
- Clear evidence of real gluten always wins over the assumption: a label
  listing wheat, a restaurant menu item, "regular pizza".

### The first times, and exposure over time

Both were added by the owner during the build.

- While the person has never answered for a plainly named food such as
  pizza, Pip's reply after logging it invites them: "I marked the pizza as
  containing gluten. If it was gluten-free, tell me and I'll remember." It
  is one line in the reply, never a question that blocks anything, and it
  stops once they have answered for that food.
- **Progress > More > Gluten exposure** shows, for the chosen range, how
  many days had a food marked "Contains gluten" or "May contain gluten",
  and opens a list of those days with the foods and their marks. The row
  appears for people with a chip or with marked foods. Pip gets the same
  list from `get_progress`.

### Fixing a mark

Two ways (owner's decision, changed during the build: marking must be easy
without the coach):

- **By hand**: tap the mark and pick one of the three results. It saves at
  once, with no chat. The food keeps its amount and nutrition, the reason
  reads "You marked this yourself.", and Pip treats that food's level as
  the person's own answer when it sees it again in recent meals.
- **Through Pip**: **Not right? Tell Pip** in the same sheet, or just say it
  in chat ("the bread was gluten-free"). Pip corrects the mark and, where
  it is a habit, remembers it as above.

## Goals

- Marks and Pip's line as described, for Celiac and Gluten-free.
- The chips editable in Settings and through Pip.
- A general shape, so the next allergy is a table entry plus its wording,
  not new plumbing (see "How it is built").
- English, Spanish, Russian and Hebrew strings, like the rest of the app.

## Non-goals

- Other allergies now. Nut allergy, Lactose-free and the rest stay plain
  chips with no marks.
- Marks on meals logged before the chip was on. No backfill.
- Pip notices about gluten, or marks in the PDF report.
- Android. It follows later with its own copies.
- Barcode or ingredient databases. The check is Pip's reading of the name,
  the photo and any label in it.

## Anti-goals

- Saying or implying a food is safe for a person with celiac.
- Any question, pop-up or confirmation about gluten after logging.
- Medical advice. The existing rule (brief general information, suggest a
  doctor or dietitian) stays.
- Gluten rules or marks reaching people without a chip.

## Constraints

- App Review: this is health-adjacent. Copy must present the mark as an
  estimate, keep the existing note "A photo cannot prove that food meets a
  dietary restriction", and make no medical or safety claim, in the app and
  in store text.
- Older backups, archives and saved foods without a mark must still load,
  and a food with a mark must survive export and restore.
- Coach edit parity: everything the person can change by hand (the chips)
  must also work through Pip.
- Dynamic Type, VoiceOver (the mark is read with the food), 44-point
  targets, and never colour alone to tell the three results apart.

## How it is built

These are the builder's calls unless marked as the owner's.

**One table drives it.** A small list of "watches" maps a chip to what Pip
checks and how strictly. Today it has two rows (Celiac: gluten, strict;
Gluten-free: gluten, clear only). A later allergy is a new row plus its
display strings.

**The result is saved per food** as a list of checks, each with what it is
about (`gluten`), a level (`contains`, `may`, `none`) and a short reason
(one sentence, bounded length, in the person's language). The list is
optional on the food so older data decodes, and the same list carries
several allergens later.

**Pip writes it through the existing tools.** The food object used by
`log_food` and `append_food` gains an optional list of checks, and
`edit_item` can replace a food's checks. `update_preferences` gains the
chips so Pip can turn them on and off. Unknown subjects or levels are
rejected at the tool boundary like other bad arguments; a missing or
invalid check must never block logging the food itself.

**Pip is told only when needed.** When the profile has a watched chip, the
request gets one extra developer message built from the table: what to
check, the strictness, the careful-person rule, the reply sentence, and
the "never safe" wording. Without a chip the request gains only what Pip
needs to turn a chip on when asked: the chip switch on
`update_preferences` and one rule sentence. It carries no check field and
no gluten rules.

**Chips for people who never ran onboarding.** The chips live inside the
onboarding answers, which need a height and birth year to exist. The
builder must give these profiles a home for the chips without inventing
body data, with one accessor so the rest of the code does not care, and
onboarding must pick the chips up if it runs later.

**Stale marks.** When a food's name is changed by hand in the meal editor,
its checks are dropped, because the reason no longer describes the food.

**Edge rules (builder's calls, listed for the owner to veto):**

- Both chips can be on together; the stricter one (Celiac) decides. Turning
  one on never turns the other off.
- A saved mark belongs to the food. It keeps showing after the chip is
  turned off or a backup is restored; only new foods stop getting marks.
  The views read the food, never the profile.
- A food with no check shows nothing: foods added or renamed by hand, foods
  logged before the chip, and any food where Pip left the check out. There
  is no "Not checked" label. An unmarked food is told apart from a checked
  one because "No gluten expected" is always an explicit mark.
- A meal logged again with `copy_meal` keeps its marks, like its nutrition.
- Marks appear wherever single foods are listed: the meal card in Coach
  (`CoachReceiptView`) and meal details. Today's meal rows show a meal
  title and totals, so they get no mark.
- The remembered habit is a line Pip merges into the preferences text
  after reading it in full with `get_preferences`. If the person deletes
  that line, the assumption ends.
- Pip's gluten sentence belongs to logging replies only, never to a reply
  that corrects a mark.
- Strings are added in all four languages the string catalog carries (en,
  es, ru, he), as existing strings are. Acceptance stays English-only per
  AGENTS.md.

**The mark's look** is a compact label with an icon and text beside the
food's amount, in the diary's existing type and colour roles: a warning
tone for Contains gluten, a caution tone for May contain, the secondary text tone
for No gluten expected. Final visuals are checked on real screenshots by
the UX reviewer before the pull request.

## Left to the builder

- Names of types, fields and tool arguments; exact prompt wording; reason
  length limit.
- Where the Settings chips sit inside Preferences and their save behaviour,
  following the screen's existing pattern.
- Exact mark layout on each surface and the sheet's presentation.
- Which tests carry the evidence: at least the tool parse and round trip
  of checks, old data decoding, the prompt staying unchanged without a
  chip, the chips changing through Pip, and a UI test of the mark and its
  sheet on a fixture meal.

## Verification

Per AGENTS.md: failing test first for each behaviour, focused native tests
through XcodeBuildMCP on the exact source SHA, the UX reviewer and senior
QA on simulator screenshots before the pull request, then the App Store
review skill on the result.
