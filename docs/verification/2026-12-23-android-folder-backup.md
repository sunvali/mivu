# Android backup to a chosen folder

Part of milestone M4 of the [Android catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md). Someone
picks a folder once and their diary keeps being written there, with the rules of iOS `FolderBackup`.

## What changed

- **Settings › Backup & export › Backup folder** opens the system folder picker and keeps access across restarts.
- A backup is written two seconds after the diary changes, and at launch when the last one did not finish. The plan proposed
  WorkManager; it is not needed, because the diary changes only while the app or its own work is running.
- **"Saved to backup folder" means the bytes are there:** the file is read back before it counts. A failure, a folder that no
  longer opens or a write cut off shows "Backup pending" until a write succeeds.
- **An older copy never wins.** A copy this diary does not descend from, or that holds a deletion this diary lacks, is left
  alone and shown as a conflict. The new file is complete under a second name before it takes the old one's place.
- Choosing another folder removes the old copy only once the new folder holds one. Deleting a profile removes its copy
  first, and a copy from elsewhere keeps the profile.
- Workouts from Health stay on the phone, as on iOS.

## Source and environment

- **Source:** `e5b14d12ea2fd9ebba973acc90a61e56bc483287`, on `main` at `698fd944`. The commit after it changes only docs.
- **Device:** emulator, Pixel 8 profile, Android 17 (API 37), arm64-v8a. Gradle with Android Studio's JBR.
- Synthetic diaries only.

## Checks

| Check | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | 546 tests, 0 failed |
| `./gradlew :app:lintDebug` | passed |
| Instrumented: `FolderBackupTest`, `FolderBackupSectionTest`, `ProfilesTest`, `ProfilesScreenTest`, `BackupExportScreenTest` | 29 tests, 0 failed |

The rest of the instrumented suite was not run.

By hand on the emulator, with the system picker and a folder on the phone: choose, save, change the diary, relaunch, rename
the folder away (pending) and retry, put a conflicting copy there (left untouched), move to a second folder, and be refused
when deleting a profile whose copy conflicts. Light, dark and 200% text.

![Saved to backup folder](android-m4/backup-saved.png)

## Reviews

- **UX review:** ship. The wording it questioned ("folder acknowledgement") is the same as on iOS and stays.
- **QA pass:** passed, one minor bug: "Saved to backup folder" stayed above a conflict, as on iOS. Fixed after the pass and
  covered by `FolderBackupSectionTest`.

## Blocked for the owner

- A cloud folder (Google Drive or similar) on a physical phone. A saved file says nothing about its upload, and the screen
  says so.
