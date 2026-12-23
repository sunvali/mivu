# Android: time zone travel

iOS #149 and #162 on Android: the diary follows the phone on a trip, and earlier meals stay where they were eaten.

## Source and environment
- **Source:** `98088f7882f572b96efc24389ba7181682637f91` (base `0648b5a6`). The commit after it adds only this record, its pictures and the parity row.
- **Emulator:** AVD `Mivu_LaneD`, Android 17, API 37, arm64-v8a. Gradle with Android Studio's JBR.
- **Data:** synthetic diaries only.

## What it does
- **Follows the phone** at launch, on return and when the zone changes, never under a running Coach request. It says "Now on New York time" with "Keep Jerusalem". A second switch within an hour, or a zone with the same clock, is silent.
- **Keep** leaves the diary on the old zone, with a tag on Today to switch, until the phone is back there.
- **Days.** The open day lasts until the cutoff in the new zone, never goes back a date, and one date is one day whatever zone it was opened in.
- **Meals** keep their own zone. Their time shows the city when the phone's clock differs, and a day eaten on two clocks has a plane icon.
- **Settings › Diary preferences** has "Set automatically" and a city list.
- **Coach** is told the local time, where the person came from and which day is open.
- **Profiles** each have their own mode; deleting a profile removes it.

## Checks
- **Unit:** `TimeZoneSyncTest` 9/9, `WakingDayInstructionTest` 1/1.
- **Instrumented on this source:** `TimeZoneShellTest` 2/2, `TimeZoneTravelTest` 9/9, `AppShellTest` 6/6, `MealTitleRowTest` 2/2, `MealDetailScreenTest` 17/17, `DiaryPreferencesScreenTest` 2/2, `TellCoachTest` 9/9, `ProfilesTest` 4/4, and `questionChipsOnlyOnLatestAndSendAnswer` alone from `CoachScreenTest`.
- **Before the review fixes and the rebase:** `DiaryDaysTest` 7/7, `ManualNutritionStoreTest` 4/4, `CoachWritesTest` 21/21, `MealEditsTest` 10/10, `MealCaptureTest` 2/2, `CoachReadsTest` 6/6, `TodayScreenTest` 20/20, `DiaryScreenTest` 14/14, `CoachProgressWritesTest` 4/4, `SupportRowsTest` 4/4, `DiaryCaptureTest` 16/16. `DiaryCaptureTest` first failed on a rule iOS does not have (a message must be in the diary's current zone); the test now states iOS's rule.
- **By hand, Tel Aviv to New York:** meals at 23:56, 00:05 and 03:55 New York time stayed on the open day, and one at 04:05 started the next. Also Keep, following again, the app closed during the change, rotation, the city list, a second profile, dark theme and font size 2.0.

## Pictures
In [android-time-zone-travel](android-time-zone-travel): the notice, the tag's dialog, settings, a travel day, and the notice in dark at font size 2.0.

## Reviews
- **UX:** ship. Fixed after it: the notice fades in and out, waits longer when the person asked Android for that, and the city list opens at the chosen city.
- **QA:** fail on two bugs, both fixed and covered by `TimeZoneShellTest`, which failed before the fix. The automatic switch did not move until the screen was reopened, and meal times on screen kept the old clock until a tab change.
- **Ponytail review:** nothing left to fix.

## Not covered
- **Blocked, owner:** a real trip on a physical phone; Coach's answers on a travel day from a live account; TalkBack by ear.
- **As on iOS:** a meal saved before zones were recorded has no city and shows the phone's clock, so its time moves with the phone. A city search with no match shows an empty list.
