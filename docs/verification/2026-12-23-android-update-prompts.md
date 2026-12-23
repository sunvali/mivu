# Android update prompts

Part of milestone M4 of the [Android catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md), with the
rules of the [iOS design](../superpowers/specs/2026-11-19-update-prompts-design.md).

## What changed

- **A newer version** on Google Play for seven days shows a card on Today, once and once more a week after it was hidden.
  Settings shows "Update available" until the update. Google Play does not name the version, so the card does not either.
- **A version below the emergency minimum** is covered by "Please update Mivu" with an update and an export. A failed check
  neither blocks nor unblocks.
- **What's New** is shown once by Pip after an update into a feature release. No Android notes are written yet.
- One prompt at a time: the morning check-in, then What's New, then the update card.

## The minimum uses its own key

The live `mivuapp.com/app-config.json` already says `"android":"1.0.0"`, while the Android app is at 0.3.1. Reading that key
would have locked every Android user out at launch. Android therefore reads `androidMinimum`, which the file does not have,
so nobody is blocked and nothing needs deploying. How to raise it is in
[App Store submission](../development/app-store-submission.md#raising-the-emergency-minimum).

## Source and environment

- **Source:** `d9702eaf259caad913eb44ae419e79ea30106fe2`, on `main` at `fef29262`. The commit after it changes only docs.
- **Device:** emulator, Pixel 8 profile, Android 17 (API 37), arm64-v8a. Gradle with Android Studio's JBR.
- Synthetic diaries, and scripted answers from Google Play and the website.

## Checks

| Check | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` (includes `AppUpdateTest`) | 551 tests, 0 failed |
| `./gradlew :app:lintDebug` | passed |
| Instrumented: `UpdatePromptsTest`, `AppShellTest`, `TodayScreenTest`, `MorningCheckInTest` | 41 tests, 0 failed |

The rest of the instrumented suite was not run. The prompts were not seen in dark mode or at 200% text.

![Update card on Today](android-m4/update-card.png)
![Please update Mivu](android-m4/update-required.png)

## Reviews

- **UX review:** ship, no blocking finding.
- **QA pass:** passed. A normal launch online neither blocks nor shows a prompt; the prompts themselves ran from scripted
  answers.

## Blocked for the owner

- The card and the Settings row against Google Play itself: it answers only for a copy that Play installed.
