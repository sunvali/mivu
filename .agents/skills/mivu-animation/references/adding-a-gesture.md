# Adding a gesture or a moment

Paths are repo-relative. Gestures are pure data; nothing here needs per-frame code.

## How a gesture is built

A `PipGesture` is a list of beats: the full pose Pip hits at a time, built from rest. Whatever a beat leaves alone rests.

```swift
PipGesture("proud") {
    $0.at(0.22) { $0.crouch(0.7) }                                  // wind up
    $0.at(0.50, hop: 0.2) { cheer(&$0); $0.tall(1); $0.wag = 1 }    // act
    $0.at(0.90) { cheer(&$0); $0.tilt = 8; $0.wag = 1 }             // hold, still moving
    $0.settle(at: 1.5)                                              // back to rest
},
```

- Helpers are in `ios/Mivu/Design/PipGesture.swift` (`arm`, `ears`, `smile`, `lids`, `gaze`, `face`, `crouch`, `tall`,
  `plant`); every control is explained in `PipFigure.swift`. Left and right are the viewer's.
- `hop`, `spin`, `hearts` and `blinks` belong to the beat they happen on.
- A gesture is played on every stance. Body numbers (`x`, `y`, `pitch`, `turn`, feet, tail) are changes from the stance;
  sitting, one arm lifts from where he sits and both arms make him stand up.
- He looks at the viewer unless the gesture has something to look at. Keep his tail on the viewer's left and his ears off the
  number beside him on Today.
- `$0 = .sitting` or `.standing` (all fours) is a whole pose, not a change. A new whole pose needs its own sculpted body in `model.py`.
- Key anticipation, action and reaction. Do not key ears, tail or scarf to trail the body; the springs do it.
- Keep lids at 0.45 or below, or fully shut. Held half shut over a smile, they look sly.
- `loops: true` repeats from the first beat. One-shots end with `settle`.

## Steps

1. Add the entry to `PipGestureLibrary.all`.
2. For a new app event also add: a `PipMoment` case; a lifetime in `MivuMotion.swift` at least as long as the gesture and at
   most 0.3 s longer; a `CompanionPose` case (and `CompanionEvent.Kind` if it is a success signal) in
   `CompanionPresentation.swift`; its source in `DiaryRootView.companionEvents`; and a case in
   `CompanionRuntime.moment(for:tapLevel:hour:)`. Idle beats go in `PipGestureLibrary.gesture(forIdle:asleep:)`.
3. Map it in `PipGestureLibrary.gesture(for:)`, the only such switch.
4. Look at it: `design-system/mivu/characters/pip/model/build.sh strip /tmp/pip.png proud`, then play it in the app
   with `-PipRigPreview`, light and dark. Under Reduce Motion he holds the middle beat (`stillPose(for:)`), so that one must
   tell the moment by itself.
5. Run `design-system/mivu/characters/pip/model/build.sh android`: Android plays the same gestures from data.
6. Tests. `PipGestureTests` and `PipRigViewTests.gesturesNeverJumpAndSettle` cover every library entry. Add a new moment
   to `everyReactionLivesAtLeastAsLongAsItsGesture`. Priority and dedupe belong in `CompanionPresentationTests`.
7. Record evidence as in [verification.md](verification.md).
