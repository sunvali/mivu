# Pip's weekly letter, with a card you can share

Spec and plan, 2026-12-11. Based on `main` at `122bf772` (iOS 1.10.0). iOS only;
Android follows later.

## Why

Pip notices one thing a day ([Pip notices](../specs/2026-11-25-pip-notices-design.md)),
but there is no weekly moment, and the only thing a person can share is a text
invite. The notices spec left a weekly letter for later and the
[diary roadmap](../specs/2026-10-19-diary-upgrades-roadmap.md) names a weekly review.

Store pitch: "Every week, a letter from Pip about how you really eat."

## What the person experiences

- Once a calendar week has ended with at least 4 logged days, Pip has a letter
  about it: 3 to 5 short true sentences with the week's dates.
- **Progress** shows a "Pip wrote you a letter" card above the range picker
  until the letter is opened. After that the letter stays one tap away as a
  "Pip's letter" row under More, so the top of Progress is not a permanent banner.
- **Today's morning check-in** carries one "Pip wrote you a letter" row on the
  first day the app is opened in the new week, until the letter is opened. That
  morning it takes the place of the daily notice row in the card (one Pip thing
  per card); the notice still shows in Coach and returns to the card once the
  letter is opened.
- Both open a sheet: Pip, the dates, the letter, and **Share**.
- **Share** sends an image through the system share sheet: Pip, "A letter from
  Pip", the dates, the lines that are safe to show, and the Mivu name. The App
  Store campaign link travels as the share's message text.

## The letter

A pure function, `WeeklyLetter.compose`, next to `PipNotices`. Plain values in
(daily reports, the report's weekly weight change, the week's meals), a letter or nil out. No model
call, no network, no database.

The week is the last complete Monday-to-Sunday week before today, the same
weeks Progress › Calendar draws, so "N of 7 days" can be checked against that
row's dots. The heading always names the dates.

| Line | Shows when | Rule reused from |
|---|---|---|
| "You logged N of 7 days." | always (N ≥ 4, else no letter) | Progress `loggedDays`: a tracked day with known kcal |
| "…and M of them landed near your calorie target." (joined to the line above) | near days are more than half of the judged days | `ProgressInsights.band == .near`; the half rule is `headline`'s `caloriesOnTrack` |
| "The food you logged most was X, in N meals." | one food is in at least 2 of the week's meals | counted here from the week's saved meals (`recentMeals`), one count per meal, names compared without case or outer spaces, newest spelling shown |
| "Protein was up from the week before." / "Protein held steady with the week before." | protein known on ≥ 3 closed days in the week and in the week before; up is ≥ 10% more on average, steady is within 10%; lower says nothing | Progress averages (closed days), `plainMacro`'s 10% |
| "Your average weight is down / up X kg from the week before." / "Your average weight held steady with the week before." | weigh-ins on at least 3 days in the week and 3 in the week before; the week's average minus the week before's; steady under 0.1 kg | `WeightProgress.changeFromSevenDaysAgoKg` for the week's Sunday, the number the morning check-in shows as "this week"; shown in the person's weight unit like that card |
| One kind idea, last | always | protein under 80% of its target on at least 60% of ≥ 3 known days (the notice's 80% and 60%, on one week instead of two); else ≥ 3 days more than 20% over or under (`PipNotices.drift`); else "Keep going just like this." |

Fewer than 4 logged days, or fewer than 2 facts before the idea, gives no
letter. The most is 4 facts and the idea: 5 lines.

No sentence carries calories, grams or portions, so the letter reads the same
for people on a portion plan (#202) who hide grams.

Sharing: the image is the letter as Pip wrote it ("A letter from Pip", the
dates, his sentences, "Pip", the Mivu name), so it keeps one voice and needs no
second set of sentences. It leaves out the weight line and the protein line: it
shows logged days, near-target days and the favourite food, and closes with
Pip's goodbye ("Keep going just like this. See you next week!") in place of any
tip, because a tip about protein or a lighter dinner says what the week lacked.
The button says so before anything is sent. There is no "include my numbers"
switch in this PR. The food name is the person's own text: it is cut at 40
characters and wrapped in direction isolates so a Hebrew name inside an English
sentence keeps its order.

The image is drawn at one fixed size and text size, in the app's language and
direction, in light colours, whatever the phone is set to.

## Loading

`DiaryViewModel.loadWeeklyLetter` does two bounded reads: `progressForDisplay`
for the 30 days ending on the week's Sunday (the week and the week before) and
`recentMeals` for the week (at most 60 meals; a week with more undercounts the
favourite food, which only makes the sentence more modest). It runs when
Progress loads its report and when Today is showing the morning card, once per
profile, day and diary change, so an edit to last week is never stale.

Which week's letter was opened, and the day the morning card first carried it,
live in `UserDefaults` per profile, like the notice log: small, disposable,
outside the backup. The morning day is set only when the full morning card is
actually on screen.

## Decisions made without the owner (asleep); all are noted in the PR

- **The campaign link is not printed in the image.** The brief asked for it
  there. A 70-character App Store URL in a picture cannot be tapped or typed,
  so the image shows the Mivu name and `mivuapp.com`, and the campaign link
  goes with the share as its message text, with its own token `ct=letter` so
  App Store Connect can tell letter shares from invite shares. Apps that drop a
  message when given a picture will send the picture alone.
- Weeks are Monday to Sunday for everyone, as Progress already draws them.
  Israel and the USA start the week on Sunday; changing that belongs to
  Progress as a whole.
- The favourite food is counted from the week's meals, not from Progress's Top
  foods, which ranks by calories and skips foods with no known energy.
- After the letter is opened the Progress card becomes a row under More.
- The morning card shows the letter only on the first day the app is opened in
  the new week, and it replaces the notice row that morning.
- A lower protein week says nothing in the facts; it can only shape the idea.
- The sheet and the image use the approved `love-it` sticker still, not the rig.
- The letter follows the "Pip's observations" switch. No new setting.
- The notices spec listed a weekly letter and weight-trend observations as
  non-goals for that work. This plan takes them up on purpose; its tone rules
  (a fact, then at most one offer, never blame) still hold.

## Non-goals

- Notifications. A letter archive. A model-written letter.
- A switch to include weight or calorie numbers in the image.
- Offers that send a message to Coach from the letter; telling Coach about the letter.
- The animated rig in the sheet. New Pip artwork. Android (parity row: pending).

## Anti-goals (from the owner)

- Guilt or streak language anywhere: no "missed", "only", "failed", "in a row".
- A number that disagrees with Progress for the same days.
- Health numbers in the shared image.

## Files

| File | Change |
|---|---|
| `ios/Mivu/Progress/WeeklyLetter.swift` (new) | `WeeklyLetter`, its lines, `compose`, `week(before:zone:)`, words, the small per-profile `WeeklyLetterStore` |
| `ios/Mivu/Progress/WeeklyLetterViews.swift` (new) | `WeeklyLetterCard`, `WeeklyLetterSheet`, `WeeklyLetterShareCard` and its `ImageRenderer` |
| `ios/Mivu/Progress/PipNoticeUITestFixture.swift` | `--pip-letter-fixture` pins a letter for UI tests |
| `ios/Mivu/Progress/PipNotices.swift` | `drift` loses `private` so the letter uses the same rule |
| `ios/Mivu/Diary/DiaryViewModel.swift` | `loadWeeklyLetter`, `weeklyLetter`, `weeklyLetterUnread`, `weeklyLetterInMorning`, `markWeeklyLetterOpened` |
| `ios/Mivu/Progress/ProgressView.swift` | card above the range picker, row under More, the sheet |
| `ios/Mivu/Diary/MorningCheckInCard.swift`, `TodayView.swift` | the letter row and its sheet |
| `ios/Mivu/Connection/OpenAIConsent.swift` | `MivuLinks.shareLetter` |
| `ios/Mivu/Localizable.xcstrings` | new strings in en, he, es, ru |
| `docs/parity.md` | row `pip-weekly-letter`, iOS partial, Android pending |

## Tests

Written first, each failing before its code.

- `WeeklyLetterTests` (unit): the Monday week on a Monday, mid-week and a
  Sunday; nothing under 4 logged days; nothing under 2 facts; the near clause
  at and below its threshold; favourite food needs 2 meals, counts a meal once
  and ignores case; protein up, steady, lower and thin data; weight down, up, steady and absent; each idea; never more than 5 lines; the
  image lines leave out weight and protein; opened and morning marks are per
  profile and per week.
- `WeeklyLetterLoadingTests` (unit, real `DiaryStore`): a seeded week loads a
  letter; opening it clears unread; the morning mark is set once; a profile
  switch never shows the other profile's letter; the image renders in English
  and in Hebrew right to left at its fixed size.
- `WeeklyLetterUITests` (UI, `--pip-letter-fixture`): the card on Progress
  opens the sheet with the letter and Share; once opened the card leaves and
  the More row opens it again; the morning card row opens the same sheet.
- `python3 scripts/ci/languages.py check`, `python3 scripts/ci/parity.py`.
- `SmokeUITests` through `scripts/ci/smoke.py` on a reserved simulator.
- Looked at on iPhone and on iPhone Duo closed and open (upright and the
  sideways two-column Progress): the card, the sheet, the morning row, the
  rendered image; English and Hebrew; largest text.

## Process

Per `AGENTS.md`: one independent UX/UI review of real screenshots and one
senior QA pass before the PR, then Ponytail Review; verdicts go in the PR, with
`Parity:` covered by the `docs/parity.md` row.

## Acceptance

- A diary with 4 or more logged days last week shows the card on Progress and,
  on the first open of the week, the row in the morning card. Fewer shows nothing.
- Every sentence is true for the week named in the heading.
- The shared image has no weight, calorie, gram or portion numbers.
- Works offline and with no ChatGPT connection.
- English, Hebrew, Spanish and Russian are complete; `languages.py check` passes.
- VoiceOver reads the card, the letter and Share; targets are at least 44 points.

## Plan review

An independent reviewer read this plan against the code on 2026-12-11, before
any code was written. Findings and what changed:

| Finding | Resolution |
|---|---|
| Blocking: `topFoods` ranks by calories with a limit and skips foods without energy, so re-ranking it cannot find the most-logged food | Counted from the week's meals instead, one count per meal |
| Blocking: the weight rule used the smoothed trend, which lags about nine days and can point the other way from Progress | First changed to a least-squares slope through the week's weigh-ins. Real screenshots then showed that 3 or 4 weigh-ins in one week are mostly daily water swings (a synthetic diary losing 0.24 kg a week read "down 0.8 kg"). It now uses the report's week-on-week average, which the morning check-in already shows, and needs 3 weigh-in days in both weeks |
| Blocking: a region-based week matches no row on Progress | Monday weeks, as Progress › Calendar draws them |
| Blocking: the campaign link is not in the image | Kept, and moved to the top of the owner decisions with the reason |
| Blocking: protein grams ignore portion plans that hide grams | No sentence carries grams, calories or portions |
| The 30-day window, its end date and "3 weigh-ins" were not pinned down | Stated under Loading and in the table (3 days with a weigh-in) |
| The view-model load could re-read on every change | Runs only where the letter can show, once per profile, day and change |
| A shared "You logged…" needs a second voice | The image is Pip's letter itself, signed by Pip; one set of sentences |
| The closing line could pad a thin letter | At least 2 facts before the idea |
| Free-text food names: length, mixed direction, sensitivity | 40 characters, direction isolates; the button states what the picture leaves out, and the share sheet shows the picture |
| `ImageRenderer` needs its environment passed in; the sticker is a bundled file, not an asset | Fixed size, text size, colours, locale and direction are set on the rendered view; loaded with `UIImage(contentsOfFile:)` |
| The morning mark must be set only when the card is on screen, and never in Coach's compact card | Stated under Loading; the compact card is untouched |
| Review passes missing; too many test files | Process section added; store tests folded into the unit file, render test into the loading file |
| Notes: thresholds differ from the 14-day notice; the notices spec's non-goals are reversed | Both stated as deliberate |

## Translation review

Hebrew, Spanish and Russian were drafted against the glossaries in
`docs/languages/` and then read by one independent reviewer agent with every
placeholder filled in. It was an agent review, not a human native review.

| Language | Finding | Resolution |
|---|---|---|
| Spanish | "y 1 de ellos quedaron" is wrong when one day was near | Reworded so no verb agrees with the number |
| Hebrew | "ו-1 מהם היו קרובים" is wrong for one day | The number moved to the end of the sentence |
| Hebrew | "פיפ כתב" gives Pip a gendered verb, twice | "הגיע מכתב מפיפ" and "קיבלתי מכתב מפיפ" |
| Russian | "Вес по тренду" reads as jargon | "Тренд веса", as the sibling strings say |
| Spanish | "se mantuvieron como la semana anterior" is stiff | "se mantuvieron estables respecto a la semana anterior" |

The three weight sentences were rewritten after this review (the week's average
against the week before); their translations were checked only by the author.

The owner reads Hebrew before it ships; the Hebrew strings are listed in the PR.

## UX/UI review (real screenshots, iPhone and Duo)

One independent reviewer agent read 30 screenshots: iPhone 17 Pro and iPhone
Duo closed, open and rotated; English and Hebrew; the largest text size; and the
shared picture in English, Hebrew and Russian. Verdict: pass with fixes.

| Finding | Resolution |
|---|---|
| The shared picture ended on "add a little protein to breakfast", which gives away what it promises to leave out | Fixed: the picture always closes with Pip's goodbye; tips stay on the phone |
| At the largest text size the card fills the screen | Fixed in part: Pip's picture leaves the row at accessibility sizes so the words get its width; the text itself stays the size the person asked for |
| The sheet's card is very wide on the open Duo | Fixed: the letter keeps a page's width (520 points) |
| Share might be unreachable at the largest text size | Not changed: the sheet scrolls and QA reached Share and Done at that size |
| The morning row sits between the calories bar and the weight field | Not changed: it sits exactly where Pip's notice row sits, which it replaces that morning |
| "You logged 4 of 7 days" points at the missing days | Not changed, owner decision: Progress already says "6 of 7 days logged" in the Calendar row and the letter uses Progress's numbers |
| A 40-character name is cut mid-word; the nav title repeats the heading; last lines break early; the Duo's left column starts lower | Not changed: rare, system text layout, or a nit |

## Ponytail Review

Read the whole diff and the code it calls (week maths in `DiaryWeek`, the two
store reads, the notice store it sits beside). Nothing must-fix.

| Finding | Resolution |
|---|---|
| Progress loaded its cards first and the letter second, so the letter's card pushed everything down on the first visit | Fixed: the letter loads first (two small local reads, then cached) |
| `recentMeals` stops at 60 meals, so a week with more undercounts the favourite food | Marked with a `shortcut:` comment; more than 8 meals a day for a week is not a real diary |
| A deleted profile leaves its small `pipLetter.<id>` mark in preferences | Not changed: the notice log beside it does the same, and it holds a date and two flags |

## QA pass (iPhone and Duo, closed and open)

One independent QA agent used both simulators like a person (card, sheet, More
row, relaunch, the switch, share sheet, dark mode, Hebrew, folding with the
sheet open) and read the logic. Verdict: no bugs in the feature.

| Finding | Resolution |
|---|---|
| The UI tests looked for a tab bar, which the closed Duo does not have | Fixed: tabs are found by name, as `PortionsUITests` does |
| A morning with Pip's observations off still used up the week's morning row | Fixed, with `aMorningWithTheSwitchOffDoesNotUseUpTheMorningRow` |
| "Plan one lighter dinner ahead" is a diet nudge in a letter that may be shared | Fixed for the picture (no tips there); on the phone it stays, in line with Pip's existing notices |
