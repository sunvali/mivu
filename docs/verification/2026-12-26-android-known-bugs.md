# Android: known bugs fixed before the closed test

The items under "Open, not blockers" in the [closed-test check](2026-12-23-android-closed-test-readiness.md), except 7, 9 and 12.

| Item | Now | Test that failed before the fix |
| --- | --- | --- |
| 1, 2 Deleted and restored diary | Health Connect stays off, also when the app stopped in the middle of the delete. Coach shows nothing of the deleted diary | `ProfilesScreenTest.aRestoredDiaryStartsWithoutWhatTheDeletedOneLeft`, `HealthWorkoutSyncTest.aDeleteCutShortDoesNotReconnectTheRestoredDiary` |
| 3, 4 Phone held sideways | Tabs stand in a side rail; Today's buttons and Coach's composer stand beside the content; Connect is reachable at every text size | `SidewaysTest` (4) |
| 5 First day with a goal | "Finish your first day to see how close you land" | `ProgressInsightsTest` |
| 6 Folder backup | "Turn off folder backup" keeps the copy; the same folder can be chosen again and continues it; deleting the diary still removes our copy | `FolderBackupTest`, `FolderBackupSectionTest` |
| 8 Dates | One style per screen language, for example "Dec 23, 2026" and "Thursday, Dec 24" in English | `DateStyleTest`, `ProgressScreenTest`, `MealDetailScreenTest`, `EditorsTest` |
| 10 Adjust total | An unchanged total leaves the meal alone | `MealEditorsTest.savingAnUnchangedTotalLeavesTheMealAlone` |
| 11 Small display issues | Long values move under their title; Today's empty goal bar has no dot; an empty Workouts page has no bare heading; Goals offers Save only after a change; "Tune with ChatGPT" is whole at the end of setup | `ProgressScreenTest`, `TodayScreenTest`, `EditorsTest`, `OnboardingScreenTest` |

## Evidence

- Source: `4a7cf4f9d0c701d34ac455c5a3fc91da1d8bb026`. Emulator `Mivu_API37`, Android 17 (API 37), 1080 x 2400, English, `America/Los_Angeles`. Synthetic data only.
- Emulator tests: the 21 related classes ran once, 271 tests. Ten failed: eight tests still expected the old dates or had wrong
  test numbers, and two lost Android's test connection to the screenshot tool. All ten passed after correcting the tests and
  closing that tool. `HealthWorkoutSyncTest` and `ProfilesScreenTest` passed again (18) after the last fix.
- The first emulator tries ran at 03:30 Israel time, before the day starts at 04:00, and day-dependent tests failed there.
  The time zone was changed for the runs above.
- Unit suite, whole, on the same app code: 646 passed, 0 failed, 0 skipped.
- Seen on the emulator upright and sideways, at normal and largest text, in English and Hebrew: [screenshots](android-known-bugs/).

## Reviews

- **UX look at the screenshots:** no blocker. It asked to settle one point: Goals shows empty fields although a goal is set. That is
  how the screen works on both apps: a date without its own goal starts empty and Goal history has the older one. Not changed here.
- **QA on the emulator:** one defect, fixed: after turning backup off and choosing a second folder, deleting the diary left the copy in
  the first (`FolderBackupTest.deletingTheDiaryAlsoRemovesTheCopyFromBeforeBackupWasTurnedOff`). A damaged old copy also no longer
  stops a delete (`afterTurningOffADamagedCopyNeverStopsADelete`). Both failed first; the class then passed 13 of 13.
  Delete and restore, sideways with the keyboard, Adjust total and Goals passed.

## Not checked

A physical phone, a signed-in Coach sideways, TalkBack by ear, a cloud backup folder, dark mode sideways, and Spanish and Russian
by a native speaker.
