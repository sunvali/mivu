# iOS trust fixes

Six reports that came up while Android was brought level with iOS. Synthetic data only.

| Report | Real? | Now |
|---|---|---|
| A food deleted from a meal keeps its old gluten mark on the Coach card | Yes, and its portion count too, also when the whole meal is gone | The card reads marks and portions from the meal as it is; a deleted food shows neither, and its row says "Removed". A saved food keeps its own until a correction is accepted |
| An invalid number in a hidden Goals field blocks Save | Yes, in both directions | Switching between grams and portions puts the saved number back in a field that leaves the screen with a number that cannot be saved. A field on screen keeps what was typed |
| "8 of 1½, 7 over" | Yes, and Pip's `dayLeft` too | What is left or over is counted from the budget shown: "6½ over" |
| Pip's picks from before the Celiac chip show no marks, only the ask-the-kitchen line | Partly, and worse: the line did not appear on picks already in the conversation | Turning the chip on now redraws them with the line. The missing marks are left alone: no card claims to be safe, "No gluten expected" is always an explicit mark, and the [approved design](../superpowers/specs/2026-11-29-gluten-check-design.md) has no "Not checked" label and no backfill |
| The delete-profile message advises a backup that deletion also removes | Yes | See below |
| "Saved to backup folder" above a backup conflict | Yes, above any failed backup | A backup with a problem reads "Backup pending" |

## What deleting a profile does to its backup

`FolderBackup.removeProfile` deletes the profile's `mivu-<id>.json` from the chosen folder, and from earlier folders
still waiting for cleanup. A folder that can no longer be found is skipped. A copy that another phone moved on is not deleted: the
deletion stops and the profile stays. A file made with **Export diary and photos** is never touched. The message now says that the
copy in the backup folder goes too, and to export first. What gets deleted has not changed.

## Evidence

Source `bc5855ca`. iPhone 17 (iOS 27.0) and iPhone Duo (iOS 27.1, closed), one `xcodebuild` run, test plan `Mivu`.

- Each fix had a test that failed first on the iPhone: 5 of 80 failed before the first fixes, then 2 of 32 before the
  corrections from the QA pass. The missing kitchen line was first shown by a failing UI journey.
- iPhone: 138 passed, 0 failed. Duo closed: 135 passed, 1 skipped (no camera chip journey there), 2 failed.
  Suites: `CoachReceiptPresentationTests`, `ProgressEditorStateTests`, `PortionsTests`, `DiaryBackupReliabilityTests`,
  `FoodChecksTests`, `CoachPicksTests`, `CoachChatLayoutTests`, `CoachAutomaticPagingTests`, `CoachPicksUITests`,
  `FoodCheckUITests`, the profile swipe-delete journey, and two throwaway screenshot journeys that are not in the repository.
- The 2 failures are both `FoodCheckUITests` journeys. They tap Back in the navigation bar, and the closed Duo puts Back in
  its side rail. The tests are unchanged here and were not run on `main` to confirm.
- Seen on the iPhone and on the Duo closed and open: the removed food, the Goals switch, "1 of ½, ½ over", the kitchen line
  under older picks, the delete message, and a real backup conflict made by advancing the file in the chosen folder.
- `python3 scripts/ci/languages.py check` passes.

## Reviews

- UX: fix first, for one thing: a deleted food without a mark looked like a saved food without gluten. Fixed with "Removed".
- QA: fix first, for one thing: a correction nobody had accepted changed the portions of a saved food. Fixed, with two smaller
  ones: an estimate never saved lost its marks, and a suggested budget came back blank in Goals.
- Ponytail Review: ship.

## Left as it was

- Under older picks the line still says "Gluten marks are estimates", though those picks have none. "These dishes weren't
  checked for gluten" would be plainer; it needs new text in every language.
- A failed backup no longer shows when the last good one was made.
- On the iPhone the keyboard can cover the reason Save is off in Goals.
- "Any copy in the backup folder": a folder that can no longer be opened keeps its copy.

## Not verified

VoiceOver by ear, the largest text size and dark mode for these screens, Spanish and Russian on screen, a real ChatGPT
account, a physical phone, and native review of the three translations.
