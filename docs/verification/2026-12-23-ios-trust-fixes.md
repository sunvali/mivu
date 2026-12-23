# iOS trust fixes

Six reports that came up while Android was brought level with iOS. Synthetic data only.

| Report | Real? | Now |
|---|---|---|
| A food deleted from a meal keeps its old gluten mark on the Coach card | Yes, and its portion count too, also when the whole meal is gone | The card reads marks and portions from the meal as it is; a deleted food shows neither. Foods waiting for review keep theirs |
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
