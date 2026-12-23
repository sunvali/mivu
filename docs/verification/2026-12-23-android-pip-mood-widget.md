# Android: Pip's mood on the widgets

iOS #206 and #212 on Android: Pip's mood on the Calories widget, and a small Pip widget.

## Source and environment
- **Source:** `d925d1e2c7694709dccd7e5055e59e726d1c59b7` (base `72d9737e`). The commit after it adds only this record, its pictures and the parity row.
- **Emulator:** AVD `Mivu_LaneD`, Android 17, API 37, arm64-v8a. Gradle with Android Studio's JBR.
- **Data:** synthetic snapshots and diaries only.

## What it does
- **Mood.** Pip's pose and one short line follow the day: hello, hungry near a usual meal time, yum for an hour after logging, proud near the target, content, good night from 22:00 to 04:00. Rules and wording are iOS's. Usual meal times come from the last seven days of meals.
- **Pip widget.** Pip, his line and a calorie ring. He is drawn larger than on iOS, because an Android 2 × 2 is taller. The smallest size leaves out the ring.
- **Battery.** One inexact alarm at the next change of mood or day, which waits for the phone to wake by itself. A new clock or time zone redraws both widgets.
- **Poses** are the six approved stickers, copied by `design-system/mivu/stickers/widget.py`.

## Checks
- **Unit:** `PipMoodTest` 16/16, `WidgetSnapshotTest` 6/6.
- **Instrumented:** `CaloriesWidgetTest` 11/11.
- **By hand on the home screen:** every mood, no diary, no target, dark theme, font size 2.0, the 04:00 change, a time zone change, taps to Today, camera and Coach, and a new and a switched profile. The alarm list held one non-wakeup alarm.

## Pictures
[Every mood](android-pip-mood-widget/moods.jpg), taken before Pip was drawn larger, and [all three widgets](android-pip-mood-widget/widgets.jpg) in light, dark and at font size 2.0.

## Reviews
- **UX:** ship. Fixed after it: the smallest Pip widget uses smaller type so his longest line fits. Left as is: at font size 2.0 the goal line is nearly as large as the figure, and the small Calories widget keeps iOS's Pip size.
- **QA:** pass. Fixed after it: at font size 2.0 the setup text ran under Pip.
- **Ponytail review:** nothing left to fix.

## Not covered
- **Blocked, owner:** a real day with the widgets on a physical phone; TalkBack by ear.
- **Not tried:** the smallest and three-cell sizes on a launcher, and other launchers.
- **Older, not changed here:** with the camera open, Mivu's Coach button on the widget opens Coach behind the camera until it is closed.
