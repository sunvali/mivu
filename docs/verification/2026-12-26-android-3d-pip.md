# 3D Pip on Android

[Plan](../superpowers/plans/2026-12-26-android-3d-pip.md). Merged on the owner's decision before a real phone ran it. The phone check below must pass before the Google Play closed test.

## Numbers

Source `4b852b67e6087e4560369aeedd1ab3b587ac8845`, flat Pip `1afb9b46`. Release-like builds (minified, compiled ahead of time), emulator
`Mivu_API37` (Android 17, API 37, 1080 x 2400, 60 Hz) on an Apple M5 Pro. Synthetic diary. Ranges are repeated runs.

| What | Flat Pip | 3D Pip | Target | |
| --- | --- | --- | --- | --- |
| Cold start, median of 9 | 78, 89, 93 ms | 85 to 92 ms | within 10 ms | met, within the noise |
| Late frames while scrolling Today | 8.1 to 8.9 % | 1.5 to 2.6 % | no more than flat | met |
| App work per scrolled frame, 95th / 99th | 9 to 10 / 20 ms | 8 / 9 ms | no more than 2 ms above | met |
| One Pip frame, drawn | not separate | 1.1 to 1.7 ms | under 4 ms on the emulator | met |
| Settled on Today: frames | 60 a second | 5 to 7 a second, 0 between idle beats | under 20 | met |
| Settled on Today: processor | 125 to 145 ms a second | 22 to 25 ms a second | under half | met |
| Memory (PSS) after scrolling | 60 to 69 MB | 68 to 75 MB | no more than 30 MB above | met |
| APK | 15.4 MB | 17.2 MB | no more than 3 MB above | met |

What is worse than flat:

- **Processor while things move.** Scrolling 165 to 190 ms a second against 139 to 143; a greeting 135 to 155 against 121 to 145. He pays it back at rest.
- **"Slow frames" while only he moves.** Android counts about half of those frames as late (flat: none), and the phone check shows 20 to 23 %
  while scrolling, with 0 skipped frames and the same frame time for both (17.4 and 17.6 ms in the second round). The app's work ends after
  4 to 10 ms; the emulator reports the picture as finished only at the next refresh. A phone has to show whether this is only the emulator.

## Checked

- Unit tests `*.pip.*` and `*.today.*`: 92 run, 0 failed.
  Run again after the last commit, which only changes how springs are listed in code and marks log text for the strings check; the emulator runs were not repeated.
- Emulator tests `PipRendererTest`, `PipCompanionTest`, `CoachComposerTest`: 42 run, 40 passed. `fillChipsWriteTheDraftAndSendNothing` and
  `suggestionsCollapseHideAndComeBackFromSettings` failed; they fail the same way on the flat build, without this change.
- [Nine gestures beside iOS](android-3d-pip/): `ios-android-1` to `3`, iOS and Android rows alternate.
- Light, dark, sideways, Hebrew, large text, rotation, background and return, quick tab changes, setup; asleep after three minutes and awake on a tap.
- [Every frame of the change from still picture to live](android-3d-pip/handover-frames.png): start, Coach, Progress, back to Today. No blank, jump or double.
- Frames drawn: background 0; asleep 0 to 22 a second; battery saver and a warm phone half of normal; hot phone 0 (held pose); animations off 0 and the flat Pip.
- A graphics error mid-way brings the flat Pip (`PipCompanionTest`).

## Reviews

- **UX look:** ship. His paws were hidden behind the Coach tray; fixed after the dark and Hebrew pictures were taken, `large-text-coach-asleep-awake` shows it.
- **QA:** one defect, a double image for one frame when he came alive; fixed. The rest of its list was finished by hand afterwards.
- **Code review:** fixed: touches beside him were swallowed, one slow frame could rule a good phone out, a greeting could be lost while loading, a stretched
  frame on resize, idle beats kept him awake.

## The emulator froze once

During QA the whole emulator hung after a forced stop. The emulator's own screenshot code was spinning (`PostWorker::screenshot` inside Apple's
OpenGL layer), after an hour of recordings. After a restart, 106 forced stops while he was drawing did not bring it back. It looks like an
emulator bug; that is not proven.

## Blocked: needs a real phone

Graphics speed, heat, battery, real late frames, and phones that offer multisampled windows (this emulator does not, so he took the other route here).

### Five-minute phone check

The test app installs beside Mivu and has its own empty diary. Best on a mid-range phone, unplugged, battery saver off.

1. Install `app-check.apk` (`./gradlew :app:assembleCheck`). Two icons appear: **Pip check** and **Mivu test**.
2. Open **Pip check** and leave the phone alone for about two minutes. Press **Share** and send the text.
3. Open **Mivu test**. Look at Pip in setup, Today, Coach and Progress. Tap him, hold him, scroll, type in Coach, change tabs quickly.
   Wrong would be: a blank spot, a flash, two Pips, jagged edges, stutter, or a warm phone.
4. Turn on "Remove animations" in the phone's accessibility settings: the flat Pip should be there.

Reading the text, Flat against 3D:

| Line | Good | Bad |
| --- | --- | --- |
| skipped | about the same | clearly more with 3D |
| frame time | within 2 ms | more than that |
| resting: CPU, frames | 3D under half of Flat | the same or more |
| one frame takes | under 8 ms | more, or "3D does not work here" |
| heat level | 0 at the end | rose during the check |
