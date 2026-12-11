# Pip's weekly letter

Plan, decisions and review records: [2026-12-11-pip-weekly-letter.md](../superpowers/plans/2026-12-11-pip-weekly-letter.md).
Branch `feat/pip-weekly-letter`, from `main` at `122bf772`.

## What changed

- Once a Monday-to-Sunday week has at least 4 logged days, Pip has a letter
  about it: days logged (and how many landed near the calorie target), the
  most-logged food, protein and average weight against the week before, and one
  kind idea. `WeeklyLetter.compose` is pure rules with Progress's own
  thresholds; nothing is sent to a model and it works offline.
- Progress leads with a "Pip wrote you a letter" card until the letter is
  opened; after that it is a "Pip's letter" row under More.
- The morning check-in carries the letter on the first morning of the week,
  in place of Pip's notice, until it is opened.
- Share sends a picture through the system share sheet. The picture leaves out
  weight, protein and tips, and is always light, one size and one text size.
  The App Store campaign link (`ct=letter`) travels as the message text.
- Everything follows the "Pip's observations" switch. English, Hebrew, Spanish
  and Russian.

## Evidence

- Tested source: `bcf69f1b67a1582ffc730b61cb310171468cfd41`. This record's own
  commit adds docs and screenshots only.
- Environment: macOS 27.0.1, Xcode 27.2 through the `xcodebuildmcp` CLI 2.6.2,
  scheme `Mivu`, test plan `Mivu`, a DerivedData directory of this checkout.
- Simulators, both clones made for this branch: "Mivu pip-weekly-letter iPhone"
  (iPhone 17 Pro, iOS 27.0) and "Mivu pip-weekly-letter Duo" (iPhone Duo,
  iOS 27.1).

| Run | Device | Result |
| --- | --- | --- |
| `MivuTests/WeeklyLetterTests` (11), `WeeklyLetterLoadingTests` (7), `PipNoticesTests` (28), `ProgressInsightsTests` (32) | iPhone | 78 passed, 0 failed |
| `MivuUITests/WeeklyLetterUITests` (2), `PipNoticeUITests` (4), `ProgressUITests/testChartCardsRenderForEveryRange`, `ProgressUITests/testEachCardOpensItsDetail` | iPhone | 8 passed, 0 failed |
| `MivuUITests/WeeklyLetterUITests` | Duo, closed | 2 passed, 0 failed |
| `scripts/ci/smoke.py` | iPhone | passed in 43 s |
| `scripts/ci/languages.py check`, `scripts/ci/parity.py` | | passed |

Test-first record: the rules were written against 11 failing tests (0 passed,
11 failed against a stub), and the two review fixes each started from a failing
expectation (16 passed, 2 failed).

The whole unit and UI plans were not run. This Mac is on US Eastern time, where
about 16 Israel-time tests already fail on `main`; none of them is in the suites
above.

## Looked at by hand

On both simulators with synthetic diaries (`--diary-progress-fixture` composes a
real letter from 90 synthetic days; `--pip-letter-fixture` pins one):

- iPhone: card, sheet, share sheet, morning row, Hebrew, the largest text size,
  dark mode.
- Duo closed: card, sheet, Hebrew, the largest text size.
- Duo open and rotated: card, sheet, the More row, the morning row; folding
  with the sheet open.

| | |
| --- | --- |
| ![Progress card](pip-weekly-letter/iphone-progress-card.png) | ![Letter](pip-weekly-letter/iphone-sheet.png) |
| ![Morning check-in](pip-weekly-letter/iphone-morning.png) | ![Hebrew](pip-weekly-letter/iphone-he-sheet.png) |
| ![Largest text](pip-weekly-letter/iphone-ax5-progress.png) | ![Dark, share sheet](pip-weekly-letter/iphone-dark-share.png) |
| ![Duo closed](pip-weekly-letter/duo-closed-progress.png) | ![Duo closed, letter](pip-weekly-letter/duo-closed-sheet.png) |
| ![Duo open](pip-weekly-letter/duo-open-progress-card.png) | ![Duo open, letter](pip-weekly-letter/duo-open-sheet.png) |
| ![Duo open, More row](pip-weekly-letter/duo-open-more-row.png) | ![Duo open, morning](pip-weekly-letter/duo-open-morning.png) |
| ![Duo rotated](pip-weekly-letter/duo-sideways-progress-card.png) | |

The shared picture, exactly as rendered (shown here at half size):

| English | Hebrew | Spanish | Russian, 40-character name |
| --- | --- | --- | --- |
| ![English](pip-weekly-letter/picture-en-usual.png) | ![Hebrew](pip-weekly-letter/picture-he-usual.png) | ![Spanish](pip-weekly-letter/picture-es-usual.png) | ![Russian](pip-weekly-letter/picture-ru-long.png) |

The rotated-Duo card and the largest-text card were captured one build before
`bcf69f1b`; the two changes after them (load order, a comment) do not touch
those views. Every other screenshot is from `bcf69f1b`.

## Reviews

A plan review, a translation review, a UX/UI review of 30 screenshots, a
hands-on QA pass on both simulators and a code review ran before the PR. Their
findings and what was done about each are in the plan.

## Not checked

- A physical iPhone or Duo; a share that actually reaches Messages, WhatsApp or
  Instagram (the simulator only shows the share sheet and its preview).
- VoiceOver speaking; labels were read from the accessibility tree.
- The translations by a native speaker. The three weight sentences were written
  after the translation review and were checked only by their author.
- The morning row after a real day change, and a letter in pounds on screen
  (both are unit tested).
