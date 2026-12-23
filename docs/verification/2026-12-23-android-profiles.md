# Android local profiles

Part of milestone M4 of the [Android catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md): separate
private diaries on one phone, as on iOS 1.12.

## What changed

- **Settings** starts with the open profile, which leads to Local profiles: switch, create, delete and sign out.
- **Deleting** asks first and removes that profile's diary, photos, unsent Coach photos and per-profile preferences, and
  nothing of any other profile. The diary's folder is renamed before it is deleted, so it is there whole or gone, and a
  deletion the app died in is finished on the next launch. Late work for a deleted diary cannot create an empty one.
- **Deleting the last profile** also disconnects ChatGPT and starts a new first diary.
- **Signing out** keeps the data. The "Welcome back" screen lists the diaries, starts a new one or restores a backup, and a
  launch asks again rather than guessing.
- **Coach** can now link to Local profiles and Backup & export when it hands something over; before, no link appeared.
- **Switching** closes every open screen, form and dialog of the diary before it.

Diary preferences come with the gluten check, in its own PR.

## Source and environment

- **Source:** `0692eebe96d147ae7d1aa3a991c8ba092bc23add`, on `main` at `ff37790e`. The commit after it changes only docs.
- **Device:** emulator, Pixel 8 profile, Android 17 (API 37), arm64-v8a. Gradle with Android Studio's JBR.
- Synthetic diaries only.

## Checks

| Check | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | 546 tests, 0 failed |
| `./gradlew :app:lintDebug` | passed |
| Instrumented: `ProfilesTest`, `ProfilesScreenTest`, `AppShellTest`, `BackupExportScreenTest` | 27 tests, 0 failed |
| Instrumented: `CoachScreenTest.settingsReceiptsOpenTheirScreen`, `CoachScreenTest.unsupportedDestinationShowsNoLink` | 2 tests, 0 failed |

The rest of the instrumented suite was not run.

By hand on the emulator: two profiles kept apart, one deleted with the other untouched, signing out and relaunching, and
deleting the last one. Light, dark and 200% text.

![Local profiles](android-m4/profiles.png)
![Welcome back](android-m4/welcome-back.png)

## Reviews

- **UX review:** one blocking finding. The delete message told people to save a backup first, but deleting a profile also
  deletes its copy in the backup folder. It now says to export first. iOS has the same wording and the same behavior.
  Fixed too: rows are spoken as a choice.
- **QA pass:** passed, no blocking bug.

## Blocked for the owner

- Disconnecting a real ChatGPT login when the last profile is deleted. Only the signed-out path ran.
