# On-device corrections on Android 17

Tested source 5598f89da9e5c6dfc12244581efbfef802a16bd4, Mac with Android Studio JBR.
All data synthetic. The on-device tests use scripted model outputs and the real diary.
No live Gemini Nano or physical camera result is implied.

- On Mivu_APK_Dec29 (API 37), two new OnDeviceCoachTest cases failed before the change.
  leftoverFractionIsNotTheEatenFraction found 0.5 slices instead of 1.5 after starting with
  two and leaving a quarter. unquotedReplacementDoesNotLogAnotherFood found a new receipt
  for “It was rye bread”. Both passed on the tested revision. The former edits a selected
  item, the latter declines the ambiguous addition. Neither guesses a new food.
- 668 JVM tests passed, including leftoversAreSubtractedOnlyWhenUnambiguous and
  aReplacementIsNotANewMealEvenIfTheModelCallsItOne. Debug lint: 0 errors, 83 warnings, 1 hint.
- Signed release APK SHA-256
  `8f114cfbc983393bdb08ed5e8b3b022a7ef530a6a9e21bf6c05fd84ae47eb011`.
  Installed over the original 0.3.1 on Mivu_APK_Dec29. Coach capture and retake left one photo.
- Earlier camera source 3214cdb24f449fbb56c9d8cd822b8ad11e96bd49 on Mivu_API37 (API 37):
  185 passed across camera, Coach, edits, Diary, Today, Progress and onboarding.
  One pinch test skipped for lack of virtual zoom.
- Final source on Mivu_API37: CoachCameraTest 8 passed, pinch skipped, CameraControlsUiTest
  6 passed, OnDeviceCoachTest 15 passed, MealEditsTest 10 passed. The runner reports
  40 including the skipped assumption. An earlier run on Mivu_APK_Dec29 encountered
  UiAutomationService already registered during notification permission setup.
