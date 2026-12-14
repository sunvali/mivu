# Pip's mood on the widgets

Plan: [2026-12-11-pip-mood-widget.md](../superpowers/plans/2026-12-11-pip-mood-widget.md).
Branch `feat/pip-mood-widget`, from `main` at `122bf772`.

## What changed

- Pip's pose and one short line on the Home Screen widgets follow the day:
  "Good morning!" before 11:00 with nothing logged, "Time for a bite?" around a
  usual meal time with nothing logged for it, "Yum! Got it." for an hour after
  a meal is logged, "Proud of you today!" at 90 to 110% of the calorie target,
  "Good night!" from 22:00 to 04:00, and "Here when you need me." otherwise,
  also over the target. No mood blames.
- A new small widget, "Pip": his line, Pip and a calorie ring (a plain figure
  without a target).
- The calories widget keeps its figures. Its Pip is now the mood pose, and the
  medium size shows the line in a small bubble.
- The widget timeline holds an entry at each mood change for the next 24
  hours, so Pip changes while the app is closed.
- Usual meal times come from the last seven days (a time seen on three days,
  to the quarter hour). Until then lunch at 13:00 and dinner at 19:00 are
  assumed.
- The snapshot file gained two optional fields; a file written by an older app
  still decodes.
- The six poses are approved stickers. The painted wave and its cutter script
  are gone.
- Fixed on the way: in tinted and clear Home Screens the medium widget's
  Snap It and Coach buttons were blank pills; their labels now show.

## Evidence

Source `4cc639f192faa26b8370abb62117bc0564f3aba4` (the runs below were made on
the working tree that became this commit). Xcode 27.2 (27B52), macOS 27.0.1.
Regular iPhone: iOS 27.0 simulator "Mivu pip-mood-widget" (iPhone 17 Pro,
`0C85D5EA-29DC-4B0B-8AD1-85A6F5DA7EFA`). Duo: iOS 27.1 simulator "Mivu
pip-mood-widget Duo" (iPhone Duo, `8D83873D-93D2-4D34-BACD-7314C9C94477`).
Plain `xcodebuild test -project ios/Mivu.xcodeproj -scheme Mivu -testPlan Mivu
-only-testing:... -parallel-testing-enabled NO SWIFT_VERSION=6.0`, not
XcodeBuildMCP's test tool. The Mac was on US Eastern time. Simulator evidence
only: nothing here was checked on a physical phone.

| Run | Device | Result |
| --- | --- | --- |
| PipMoodTests, WidgetSnapshotTests, WidgetSnapshotWriterTests, UsualMealTimesTests | iPhone | 25 tests in 4 suites, all passed |
| PipMoodTests | Duo | 13 tests in 1 suite, all passed |
| `python3 scripts/ci/smoke.py --simulator-id 0C85D5EA-…` | iPhone | passed in 90 s |
| App launch without arguments | Duo | opens (setup screen) and writes a snapshot with `hasDiary` and no logged time |
| `python3 scripts/ci/languages.py check` | | passed |

Three test runs on the iPhone simulator ended before any test started ("The
test runner hung before establishing connection", once "server died" right
after a simulator restart). They are not counted. The run above followed a
fresh boot of that simulator.

The whole `MivuTests` and `MivuUITests` plans were not run. No UI test was
added: no in-app screen changed.

`timelineEndsYumAnHourAfterLoggingNotAtTheNextQuarter` was seen failing before
its fix. The other tests were written before the code they cover but could not
be seen failing, because they did not compile without the new types.
`aDamagedLoggedTimeIsIgnoredInsteadOfCrashingTheWidget` was added with its
guard and was not run without it.

Named tests for the behaviour:

- Each mood and its edges: `helloInTheMorningUntilSomethingIsLogged`,
  `noDiaryWavesAtAnyHour`, `hungryAroundAUsualMealTime`,
  `lunchAndDinnerAreTheDefaultMealTimes`, `loggingAroundTheMealStopsHungry`,
  `yumForAnHourAfterLoggingEvenAtNight`, `goodNightFromTenUntilFour`,
  `proudNearTheTargetAndNeverHungryOnceThere` (over the target is content),
  `hoursAreReadInTheGivenZone`.
- Pip changes while the app is closed: `timelineHasAMomentAtEachChangeForADay`,
  `timelineEndsYumAnHourAfterLoggingNotAtTheNextQuarter`,
  `timelineWithoutASnapshotIsOneWave`.
- Old and damaged files: `fileFromAnOlderAppStillDecodes`,
  `aDamagedLoggedTimeIsIgnoredInsteadOfCrashingTheWidget`.
- The writer and the usual meal times: `WidgetSnapshotWriterTests` (saved meals
  only, the times passed through) and `UsualMealTimesTests` (three days, the
  quarter hour, night meals left out).

## On the Home Screen

Each state was put on the Home Screen with two Debug-only review hooks: the
launch argument `--widget-snapshot-fixture '<snapshot json>'` (the app writes
that snapshot instead of the diary's) and a time zone name in the file
`widget-review-zone` in the app group (the widgets read their clock in that
zone). Release builds read neither. Every snapshot was synthetic.

| Capture | Shows |
| --- | --- |
| [iphone-light-all-moods.png](pip-mood-widget/iphone-light-all-moods.png) | iPhone, light: hello, hungry, yum / proud, content, good night / over the target, no target, no diary |
| [iphone-dark.png](pip-mood-widget/iphone-dark.png) | iPhone, dark: six moods |
| [iphone-tinted.png](pip-mood-widget/iphone-tinted.png), [iphone-clear.png](pip-mood-widget/iphone-clear.png) | iPhone, tinted and clear |
| [iphone-hebrew-russian-spanish.png](pip-mood-widget/iphone-hebrew-russian-spanish.png) | Hebrew, Russian, Spanish: hungry, proud, content, no target |
| [iphone-russian-largest-text.png](pip-mood-widget/iphone-russian-largest-text.png) | Russian at Extra Large text, the largest size the widgets follow |
| [duo-closed-light.png](pip-mood-widget/duo-closed-light.png), [duo-open-light.png](pip-mood-widget/duo-open-light.png) | Duo closed and open, light: hungry, proud, good night, no target |
| [duo-closed-dark.png](pip-mood-widget/duo-closed-dark.png) | Duo closed, dark |
| [duo-closed-tinted.png](pip-mood-widget/duo-closed-tinted.png), [duo-open-tinted.png](pip-mood-widget/duo-open-tinted.png) | Duo closed and open, tinted (dark and light tint) |

The two iPhone tinted and clear sheets were taken one build earlier: since
then the medium bubble got wider and the ring's figure larger, nothing else.
The Duo tinted sheets are from the final build.

Checked by hand on the simulators during the QA pass:

- The mood changed with the app closed: a "Good morning!" Home Screen at 08:12
  UTC read "Time for a bite?" at 08:17, across the 08:15 entry, with no launch.
- The app's own writer: after a manual 300 kcal meal on the iPhone simulator
  the snapshot file gained the logged time and the widgets read "Yum! Got it."
- Tapping the Pip widget opens Today; Snap It and Coach in the medium widget
  still open the camera screen and Coach.
- The widget gallery lists Calories and Pip, with Pip's description.
- At the largest accessibility text size nothing is clipped (the widgets stop
  growing at Extra Large).

## Reviews

- **Plan review**: recorded in the plan with each resolution.
- **UX/UI review** of the screenshots: pass with fixes. Fixed: the medium
  bubble shrank long lines to a small size (now wider, and it shrinks at most
  to 85%; the Russian "content" line was shortened, the Spanish one already
  had been); the ring's figure was small (now larger). Left for the owner: the
  hungry sticker can read as worried at small size (no new art in this
  change); "proud" praises being near the calorie target; the medium widget
  without a target is tight above the buttons, as it was before.
- **QA pass**: pass with fixes. Fixed: "Yum" could last up to 74 minutes
  because the timeline only changed on quarter hours (it now ends an hour after
  logging). Added tests for no target and a damaged logged time.
- **Code review**: one fix, the guard against a damaged logged time. Noted and
  left: someone who eats at five or more regular times gets as many hungry
  windows.

## Not verified

- A physical iPhone or Duo: real Home Screen refresh timing over a day, and
  the widget's memory use.
- VoiceOver itself. The accessibility tree reads the Pip widget as one element
  ("Time for a bite?, 420 of 2,000 calories eaten") and Pip's image is hidden,
  but the simulator's tree still lists the image name and did not list the
  medium widget's bubble text, so what VoiceOver speaks there is not proven.
- Lock Screen sizes: their views are unchanged and were not captured again.
- Daylight-saving days: the hungry rule can be an hour off that day (marked in
  `PipMood.swift`).
- Hebrew, Spanish and Russian lines were not read by a native speaker.
- `design-system/mivu/stickers/test_pack.py` has one failure,
  `test_messages_labels_match_the_app`, that is also on `main`.
- Android: pending in `docs/parity.md`.
