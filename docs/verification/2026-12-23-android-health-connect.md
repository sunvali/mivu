# Android: workouts from Health Connect

iOS #147 (Apple Health) on Android, milestone M12: a run recorded on a watch lands in the diary and earns back food budget.

## Source and environment
- **Source:** `04fd5cc96495ee333fdc51db203bd4775f70d34d` (base `1c6df1d2`). The commit after it adds only this record, its pictures, the parity row and the Play draft.
- **Emulator:** AVD `Mivu_Health`, Android 17, API 37, arm64-v8a, with the system's own Health Connect. Gradle with Android Studio's JBR.
- **Data:** synthetic only. Two small apps made for this check, "Synthetic Watch" and "Synthetic Tracker", wrote the workouts.

## What it does
- **Settings › Health Connect** explains what is read, then asks Android for two read permissions: exercise and active calories burned.
- **Workouts of the last 7 days** appear on their day in the diary with the app that recorded them. A workout never opens a day of its own.
- **Budget:** the iOS rule. Active calories only; Health first, the earliest saved among overlaps, a hand-logged copy left out with an offer to remove it. Today, Progress and the widget share one sum.
- **Edits and deletions** at the source follow. A workout deleted in Mivu does not come back.
- **Refused, taken back or missing:** the switch goes off with a neutral explanation, and imported workouts stay. The section is hidden on a phone without Health Connect.
- **Private:** Coach, feedback, reports, logs and folder backups never get these workouts. They leave the phone only in an export or Android's phone-to-phone transfer.
- **Restore:** an iOS export with Health workouts survives the round trip, and restoring a backup keeps this phone's own.

## Different from iOS, on purpose
- **When it reads:** each time Mivu comes on screen or another profile opens. Background reads need one more permission.
- **Calories:** Health Connect sessions carry none, so Mivu adds up the same app's active-calorie records for the workout's time. A record reaching outside it counts by its share. Health Connect's own totals gave no calories for an app missing from its priority list.
- **Access taken back** turns the switch off. iOS cannot tell.
- **Removing a hand-logged copy** asks first, because it deletes any logged sets.
- **Deletions made more than 30 days after the last read** are not reported by Health Connect; by then those workouts are outside the 7 days.

## Checks
- **Unit, on `156a9d71`:** `HealthConnectReaderTest` 3/3, `ExerciseCreditTest` 5/5, `DiaryRestoreTest` 10/10, `DiaryMathTest` 10/10, `TodayViewModelTest` 9/9, `WorkoutBurnLineTest` 1/1. Lint has no errors.
- **Instrumented, on `156a9d71`:** 113/113: `HealthWorkoutSyncTest` 13, `CoachReadsTest` 6, `FolderBackupTest` 7, `ProgressQueriesTest` 9, `EditorsTest` 10, `ProgressScreenTest` 11, `TodayScreenTest` 20, `SupportRowsTest` 4, `ConnectionScreenTest` 19, `ProfilesScreenTest` 3, `CaloriesWidgetTest` 11.
- **Instrumented, on `faf4509d`, after the UX fixes:** `EditorsTest` 11/11, `TodayScreenTest` 20/20. The change after it, importing on a profile switch, was checked by hand only.
- **Minified release build of this source:** it imports a workout and its edit from the real Health Connect. `ReleaseSmokeTest` 5/6: `androidAndIosFixturesDecode` **fails** because it compares JSON as text, and `android-v4-full.json` has diet checks, the portion plan and picks in another key order (and `12` for `12.0`). This branch changes neither the fixture nor the archive code; the same test was not run on `main`. It needs a fix before the release gate.
- **By hand, against the real Health Connect:** both permissions, only one, neither, and calories taken back later; the reason screen from Android's own privacy link; an edit (400 to 450 kcal) and a deletion at the source; the same run from two apps counted once; an hourly-style record counted by its share (300 of 600 kcal); a deletion in Mivu that survived a later edit at the source; a hand-logged copy, its warning and removal; a profile switch; Today in dark at font size 2.0.

The hand checks found two bugs the synthetic tests could not: Health Connect's totals returned no calories, and a calorie record that began before the workout was missed. Both are fixed.

## Pictures
In [android-health-connect](android-health-connect): settings, the explanation, Android's permission screen, the reason screen, a refusal, Today with a duplicate (and in dark at font size 2.0), the workout list, a workout and its deletion.

## Reviews
- **UX:** fix first, for "Remove" deleting a workout in one tap; it now asks. A failed save no longer reads as a refusal, and the alignment notes are fixed. Left as on iOS: the wording "No workouts yet?" after an import.
- **QA:** pass, no blocking bugs. Fixed after it: switching profile now imports.
- **Ponytail review:** ship, no findings.

## Not covered
- **Blocked, owner:** what real Garmin, Samsung Health and Pixel Watch apps write. An app that writes only total calories shows "without calories" and earns nothing. Also Android 12 and 13, where Health Connect is a Play app, TalkBack by ear, and Play's review of the declaration.
- **After moving from an iPhone,** a run from the last 7 days can be listed twice, once from each phone. It is credited once.
- **After midnight, before the day cutoff,** a workout goes to the calendar date, as on iOS.
- **Android stops asking after repeated refusals.** The person must then find Mivu inside Health Connect; Android does not let an app open its own page there.
- **Languages:** the new strings are English only until the Android translations land.
