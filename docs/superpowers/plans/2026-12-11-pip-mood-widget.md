# Pip mood widget: spec and plan

Source: main `122bf772`. iOS only; Android is pending (parity row).

## Goal

"Pip lives on your Home Screen and reacts to your day." On the widgets Pip's pose
and one short line follow the person's day, and keep changing while the app is closed.

| Mood | When (first match wins) | Pose | Line |
|---|---|---|---|
| yum | a meal was logged in the last 60 minutes | yum | Yum! Got it. |
| goodNight | 22:00 to 04:00 local | good-night | Good night! |
| proud | eaten is 90% to 110% of the calorie target | you-got-it | Proud of you today! |
| content | eaten is over 110% of the target | ok | Here when you need me. |
| hungry | 30 minutes before to 90 minutes after a usual meal time, and nothing logged since 90 minutes before it | hungry | Time for a bite? |
| hello | before 11:00 with nothing logged | hi | Good morning! |
| content | any other time | ok | Here when you need me. |

Kind only: no sad pose, no guilt, no streaks, and no line that names an amount.
Over the target Pip is simply content, and never hungry. Hours are the phone's own
clock. With no diary yet Pip waves beside the existing "Set up Mivu" text and says
no line.

"Usual meal time" comes from the person's own diary: saved meals with a real time
from the seven days ending yesterday (the read Pip's notices already make), grouped
within 90 minutes; a group seen on three or more days gives its median, rounded to
15 minutes. Only meals between 04:00 and 22:00 count. With no such group the
defaults are 13:00 and 19:00.

## Non-goals

- Android (row in `docs/parity.md`, pending).
- Protein and a meal count in the snapshot: no mood reads them. Add them with the
  first mood that does.
- Lock Screen families, the Live Activity and the control: unchanged.
- Animation in the widget, new artwork, new poses.
- A setting to turn moods off, and per-meal lines ("Lunch time?").

## Design

1. **Snapshot** (`ios/Shared/WidgetSnapshot.swift`): two optional fields, so a
   file written by an older app still decodes: `lastLoggedAt` (latest `capturedAt`
   of today's saved meals, so Pip reacts to the act of logging, also for a meal
   entered late) and `usualMealMinutes` (minutes after local midnight).
   `afterRollover()` also clears `lastLoggedAt`.
2. **Mood** (`ios/Shared/PipMood.swift`, new, pure): `PipMood.choose(_:at:)` holds the
   table above. `PipMood.timeline(_:from:)` samples each quarter hour for the next
   24 hours and returns an entry whenever the mood or the rolled-over snapshot
   changes (about 6 to 10 entries).
3. **Provider** (`CaloriesWidget.swift`): the timeline's `PipMood.Moment` (date,
   snapshot, mood) is the widget entry, replacing `CaloriesEntry`; the provider
   returns that timeline with `.after(now + 24 h)`, one reload a day, so Pip keeps
   living when the app stays closed for days. The app still reloads on every change.
4. **Writer** (`WidgetSnapshotWriter.swift`, `DiaryViewModel`, `TodayView`,
   `HealthWorkoutSync`): the view model loads the usual meal times once per active
   day with the existing bounded `recentMeals(from:to:)` read and keeps them with
   that day's ID, so another profile's times are never published; the snapshot is
   published again when the read lands. `PipNotices.minutes` becomes internal so
   both use one rule for "a real meal time".
5. **Art**: six approved stickers (`hi`, `hungry`, `yum`, `you-got-it`,
   `good-night`, `ok`) copied from `design-system/mivu/stickers/exports/imessage`
   (408 px, with their die-cut outline): the stills as they are, and one frame of
   each animated one. `design-system/mivu/stickers/widget.py` makes the copies. All
   six are the rig's Pip, so he is one drawing across moods and matches the app. The
   painted `PipWave` is then unused and is deleted with its cutter script, once the
   dark, tinted and clear captures pass.
6. **Views**: the calories widget (small and medium) shows the mood pose where
   `PipWave` was; the medium one adds Pip's line as a small bubble above him. A new
   small widget "Pip" (`com.yakov103.mivu.pip`) shows the line, Pip and a calorie
   ring. Poses keep `widgetAccentedRenderingMode(.accentedDesaturated)`; the ring is
   `widgetAccentable()`. Pip stays hidden from VoiceOver; the line and the calories
   figure are read.
7. **Strings**: six lines plus the new widget's name and description, in English,
   Hebrew, Spanish and Russian in `ios/MivuWidgets/Localizable.xcstrings`, following
   the three glossaries.
8. **Review hook** (DEBUG only): launch argument `--widget-snapshot-fixture '<json>'`
   writes that snapshot and reloads the widgets instead of publishing the diary, so
   each mood can be put on a Home Screen without waiting for the hour. The widget
   extension cannot see launch arguments or the simulator's environment, so a
   `widget-review-zone` file in the app-group container (a time zone name) moves
   the widget's clock in DEBUG builds; release builds read neither.

## Files

| File | Change |
|---|---|
| `ios/Shared/WidgetSnapshot.swift` | two optional fields; rollover clears `lastLoggedAt` |
| `ios/Shared/PipMood.swift` | new: `choose`, `timeline` |
| `ios/Mivu/WidgetSnapshotWriter.swift` | fill the new fields; usual meal times; DEBUG fixture |
| `ios/Mivu/Progress/PipNotices.swift` | `minutes` internal |
| `ios/Mivu/Diary/DiaryViewModel.swift`, `TodayView.swift`, `ios/Mivu/Health/HealthWorkoutSync.swift` | load and pass usual meal times |
| `ios/MivuWidgets/CaloriesWidget.swift` | entry mood, timeline, mood pose, medium line, DEBUG review zone |
| `ios/MivuWidgets/PipWidget.swift`, `MivuWidgets.swift` | new small widget |
| `ios/MivuWidgets/Assets.xcassets/Pip*.imageset` | six poses in, `PipWave` out |
| `ios/MivuWidgets/Localizable.xcstrings` | new keys, four languages |
| `design-system/mivu/stickers/widget.py`, `README.md`; `characters/pip/widget/` | copy script; old cutter out |
| `ios/MivuTests/PipMoodTests.swift`, `WidgetSnapshotTests.swift` | tests below |
| `docs/parity.md`, `docs/verification/2026-12-11-pip-mood-widget.md` | parity row, evidence |

## Tests (written first)

`WidgetSnapshotTests`: a snapshot file without the new keys decodes; rollover clears
`lastLoggedAt`; the writer fills `lastLoggedAt` from saved meals only; usual meal
times need three days, round to 15 minutes and ignore night meals.

`PipMoodTests`: one test per row of the table, plus: yum beats night; logging inside
a meal window stops hungry; defaults apply without usual times; no diary is hello;
the timeline for a quiet day has an entry at each boundary and zeroes calories at
rollover.

Views: no in-app screen changes, so no new UI test. `scripts/ci/smoke.py` once on the
iPhone simulator because `TodayView` is touched; `languages.py check`.

## Acceptance

- Focused suites pass on a dedicated iPhone simulator; the count is recorded.
- On an iPhone simulator and an iPhone Duo simulator (closed and open): the calories
  widget small and medium and the Pip widget, in light, dark, tinted and clear, each
  pose readable at about 55 points, nothing clipped in Hebrew or Russian.
- An old snapshot file still shows calories after the update.
- `languages.py check` and the parity check pass.

## Plan review (2026-12-11)

One independent reviewer read this plan and the code it touches. Findings and what
was done:

| # | Finding | Resolution |
|---|---|---|
| 1 | Blocking: raw rig frames without the outline lose the feet and the z's on dark, tinted and clear backgrounds; deleting `PipWave` before those captures is unsafe | Accepted. A side-by-side render confirmed it. The widget uses the outlined sticker exports; `PipWave` goes only after the captures pass |
| 2 | Blocking: "no diary" would say "Good morning!" at 15:00 | Clarified: with no diary the set-up text shows and Pip says no line |
| 3 | Blocking: a publish before the usual-times read lands, or after a profile switch, could carry wrong times | Accepted: times are kept with the active day's ID and the snapshot is published again when the read lands |
| 4 | Blocking: hungry at default times can read as nagging for new people, fasters and once-a-day loggers; show it only for learned times, and not without a target | Kept the defaults, on purpose: the request is a widget that pulls people back, and the first week is when it matters. The nudge is a question, lasts two hours, stops once anything is logged and never shows at or over the target. Flagged in the PR as the owner's call; turning the defaults off is one line. A target is not needed to be hungry |
| 5 | The animation skill says never celebrate food amounts; proud reads the amount | Kept as requested ("proud near the target"); the line names no amount, like the app's own "near target" notices. Flagged in the PR |
| 6 | Usual times past midnight cannot match a clock window | Accepted: only meals from 04:00 to 22:00 count |
| 7 | 04:00 and 22:00 are fixed while the day cutoff is a setting | Kept: the night band is about the clock, not the diary day. With another cutoff Pip is content until the day rolls over |
| 8 | A snapshot that is days old still drives hungry and hello | Kept on purpose: this is the closed-app case the feature is for. Calories are zeroed at rollover; the moods then need only the clock and the usual times |
| 9 | After travel with the app closed the snapshot's zone is wrong | Accepted, and simpler: moods read the phone's clock, so the snapshot carries no zone |
| 10 | A meal logged late for an earlier time gives yum | Accepted as intended and stated in the design; test that only saved meals count |
| 11 | No stated Dynamic Type or right-to-left behaviour for the line | Accepted: two lines at most with a scale floor, the existing size cap, Hebrew and Russian in the captures |
| 12 | Over-building: the DEBUG fixture, the crop script, quarter-hour sampling | Crop script dropped with finding 1. The fixture stays: it is the only way to put a chosen mood on a real Home Screen, which the acceptance needs. Sampling stays: one loop is simpler than a boundary list and cannot miss an edge. Mood previews added |
