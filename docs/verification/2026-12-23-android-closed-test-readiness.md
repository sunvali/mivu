# Android: ready for a closed test?

**Verdict: the app is ready for a Google Play closed test, once the owner's first five phone checks below pass.** Nobody has
signed in to ChatGPT with this version on a real phone, and an emulator cannot prove that. No other blocker is open.

This is M-final of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md).

## What was tested

| Check | Commit | Result |
| --- | --- | --- |
| `:app:testDebugUnitTest`, whole suite | `587cdfb7a1767840ac5ccc4c1e260fa13d2b8c85` | 643 passed, 0 failed |
| Emulator suite, whole, in two halves | `587cdfb7a1767840ac5ccc4c1e260fa13d2b8c85` | 806 run: 792 passed, 11 failed, 3 skipped themselves |
| The 11 failures, after [#248](https://github.com/sunvali/mivu/pull/248) | same app code | all pass |
| The 3 that skipped themselves, run alone | app code of `8e71d017` | all pass |
| Whole unit suite again after the fix in [#249](https://github.com/sunvali/mivu/pull/249) | `988f9d386f6f7483b20bc2406dc998102d1d2b07` | 643 passed, 0 failed |
| Screens that fix touches: `PortionsFlowTest`, `ManualNutritionScreenTest`, `MealDetailScreenTest`, `MealEditorsTest`, `MealTitleRowTest`, `CoachScreenTest` | same | 68 passed |
| Minified release build, `ReleaseSmokeTest` | `8e71d017b7d8bd61ea2c81d7d9a94f9ea806171d` | 6 passed; 16 KB alignment passes |

The whole emulator suite was not repeated after #249, which changes how a half portion is displayed and nothing else.

Device: two emulators, Pixel 8 profile, Android 17 (API 37), arm64-v8a, English, `Asia/Jerusalem`. The release build is the
minified one with the debug signature, not the owner's key. Synthetic data only, and no ChatGPT sign-in.

Suites that passed here and are named in [parity](../parity.md): `SampleAnalyzerTest`, `MealAnalysisWorkerTest`,
`MealComposerScreenTest`, `PipLineTest`, `CoachComposerTest`, `ManualNutritionScreenTest`, `MealDetailScreenTest`,
`PortionsFlowTest`, `DiaryScreenTest`, `TodayScreenTest`.

## Is diary data safe?

- **Upgrade from the last Android build (0.3.1):** a full synthetic diary plus a meal, a weight, a reminder and another
  day start entered by hand. After installing the new release over it, all 594 exported values are kept. Only three unsent Coach messages
  changed, from "sending" to "waiting for connection", as they should. The settings survived too.
- **The release smoke failure:** the fixture was old, not the data. Every archive fixture was decoded, exported and
  compared value by value before the fixture was touched: 568 values and no difference for both version 4 files. Only the
  order of fields and `12` against `12.0` differed.

## The known failures

| Failure | Cause | Could a person hit it? |
| --- | --- | --- |
| `ReleaseSmokeTest.androidAndIosFixturesDecode` | Outdated fixture | No |
| `ManualNutritionScreenTest.blankNutrients…` | The test tapped a field the keyboard covered | No, the page scrolls |
| `CoachHistoryScreenTest.mealAskPip…` | The test tapped a meal under the floating buttons | No, the list scrolls clear of them |
| `OnboardingScreenTest` timeouts | The keyboard moved Continue while the finger was down, which cancels the tap | Only by tapping in the instant the keyboard opens. A second tap works and nothing is lost |
| `SignInReturnTest` never ran | It asked Android for a browser in a way Android always answers "none"; it was also too quick for Chrome | No. The test runs now: the sign-in tab closes and Mivu comes back |

## Fixed

- **Hebrew showed half portions backwards:** "1½" read as "½1", so a person could misread what is left for the day. Fixed at the
  shared formatter in #249, with a test that failed first.
  ![Half portions in Hebrew](android-closed-test/today-hebrew-halves.png)

## The rough edges

- **Coach on its side without ChatGPT:** real, not a blocker. The composer and Pip's bubble hide the chat and the Connect button. Portrait
  is fine, messages are kept, and Settings › Coach AI also connects.
  ![Coach on its side](android-closed-test/coach-landscape.png)
- **Connect at the largest text:** fully visible in portrait in English, Russian and Spanish. Cut only on its side.
- **Wide widget at 200% text:** not reproduced. The buttons were whole in English and Russian on a Pixel launcher at 4 × 2.

## Open, not blockers

Most useful first. The ones marked iOS behave the same there, so fix both.

1. After deleting a diary and restoring it, the Health Connect switch is on again (`DiaryRepository.deleteProfile` keeps it).
2. After deleting a diary and restoring an older copy without a restart, Coach's chips show the deleted diary until the next save.
3. Coach on its side without ChatGPT, as above.
4. Today on its side: the fixed buttons leave little room, and almost none at the largest text.
5. Progress says "Set a calorie goal" on the first day although one is set (iOS).
6. Folder backup has no off switch; choosing another folder or deleting it is the only way.
7. A past day with nothing logged has no manual "+"; without ChatGPT a person must log on another day and move the meal.
8. Dates differ between screens in English: "December 23", "23 December" and "2026-12-23", also in the delete question.
9. The widget can differ from the app by 1 kcal when a total ends in exactly .5 (iOS).
10. Adjust total can be saved unchanged and then rounds the meal, for example 30.5 to 30.
11. Progress shortens some values at normal text size; bars show a dot at zero; an empty Workouts page has a bare
    heading; Goals offers Save with nothing changed; "Tune with ChatGPT" is half hidden at the end of setup.
12. iOS probably shows the same reversed halves in Hebrew: its formatter joins them the same way. Not checked on a device.

## Reviews

- **UX review of the whole app:** ship, no blocker. Its first finding is the Hebrew fix above; the review ran before it.
- **QA of the whole app on the release build:** pass, no blocker, no crash and no lost or doubled entry. It covered setup,
  logging, a celiac profile, portions, three to four profiles, file and folder backup, broken files, travel to Tokyo and New York, the day
  start, Health Connect permission, the small widget, four languages, process death and airplane mode.
- **Not covered by either:** real Coach replies, Undo after them, TalkBack by ear, delivered notifications and a workout
  import (that one passed on a release build in the [Health Connect record](2026-12-23-android-health-connect.md)).

## Owner phone checklist

Every item is `blocked` until done on a real phone, with the exact AAB you will upload and your own ChatGPT account.
**Already have Mivu on that phone? Export the diary first:** a build signed with another key must be uninstalled, which deletes it.

**Must pass before you invite testers**

1. **Sign in.** Settings › Coach AI › Connect ChatGPT. The browser closes by itself and it says "ChatGPT connected". Close Mivu
   fully, open it: still connected. Disconnect, then connect again.
2. **Log by text.** Send "two boiled eggs and a slice of toast", leave the app at once, return after a minute. The meal is
   saved once, with calories.
3. **Log by photo.** Snap It on a plate of food. The meal is saved with an estimate. Also try the lenses, focus and flash.
4. **The next day.** Send another message after the phone sat overnight. It works without signing in again.
5. **Keep your data.** Export the diary, delete a meal, restore the file as a new profile. Everything is there.

**During the first days of the test**

6. **Notifications.** The morning check-in arrives at its time; a Coach reply arrives when Mivu is closed; tapping each opens the right place.
7. **Voice.** Tap the microphone, say "a banana and a coffee". The words appear before you send.
8. **Coach with your settings.** With Celiac on, log bread: it is marked. With portions on, log a meal: the count is sensible, and a
   photo of a dietitian's plan is read. Ask for picks from a menu photo and tap "I had this". Ask it to skip missed days,
   then Undo.
9. **Reports reach you.** Long-press a Pip reply › Report reply, and Settings › Send feedback. Both arrive in your inbox.
10. **Widgets.** Add both. They change after a meal and start again the next morning; Snap It and Coach open.
11. **Folder backup to Google Drive.** Choose a Drive folder, log a meal, and see the new file in Drive from another device.
12. **Health Connect.** Turn it on with a watch app that shares workouts (Garmin, Samsung Health or Pixel Watch). A workout
    appears on the right day, once, with calories.
13. **TalkBack.** With it on, go through setup, Today and one Coach message, in English and in Hebrew. Everything has a name.
14. **After Play installs it:** Share Mivu and Rate Mivu open the store, and an update offers itself after a week.

**If you have the chance**

15. Import Pip's stickers into WhatsApp.
16. A real trip to another time zone: old meals keep their time and today makes sense.
17. A free ChatGPT account: Mivu explains that a paid plan is needed.
18. Gemini Nano on a phone that supports it. Until then, remove it from the store text.
19. An Android 12 or 13 phone: copy a reply, and Health Connect.
20. Hebrew, Spanish and Russian read by a native speaker ([sentences to check](../languages/android-review.md)).
