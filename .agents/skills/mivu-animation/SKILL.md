---
name: mivu-animation
description: Use when changing or diagnosing Mivu companion animation, the Pip rig artwork, gestures and moments, Today/Coach pose transitions, character selection, motion accessibility, or animation verification.
---

# Mivu companion animation

Keep Pip alive and readable at phone size, with interruptible feedback and responsive
native controls. He is a live 3D character: one skinned mesh, our own renderer (Metal on
iOS, OpenGL ES 3.0 on Android) and spring physics, no recorded clips and no third-party
runtime. Android falls back to the flat layered rig where animations are off or the phone
cannot draw him. Lottie, Rive and Core Animation plans are
historical. Paths below are repo-relative.

## Read and locate

- Visual authority: [character sheet](../../../design-system/mivu/characters/pip/character-sheet.pdf)
  and `reference.png`, `storyboard.png` beside it. The motion caps in the sheet are loosened; the
  current contract is [MOTION.md](../../../design-system/mivu/characters/pip/MOTION.md).
- Authoring: [AUTHORING.md](../../../design-system/mivu/characters/pip/AUTHORING.md)
  and the [model README](../../../design-system/mivu/characters/pip/model/README.md).
- Adding a gesture or moment: [recipe](references/adding-a-gesture.md).
- Commands, test selection and evidence: [verification recipe](references/verification.md).

| Change | Owner |
|---|---|
| Shape, paint, skeleton | `design-system/mivu/characters/pip/model/model.py`, built by `model/build.sh` |
| Generated mesh and still pictures | `ios/Mivu/Resources/Characters/pip/pip.mesh`; `ios/Mivu/Assets.xcassets/Companion/Pip/`; never hand-edit |
| Face, light, colours, drawing | `ios/Mivu/Design/PipShaders.metal`, `PipRenderer.swift` |
| Controls and bones | `PipFigure.swift` |
| Pose vocabulary and stances | `PipGesture.swift` |
| Springs, breath, follow-through, hops, particles | `PipMotion.swift` |
| View, framing, frame rate | `PipRigView.swift` |
| Gestures and moment mapping | `PipGestureLibrary.swift` |
| Idle beats | `PipIdleScheduler.swift` |
| Debug review screen | `PipRigPreview.swift` (launch with `-PipRigPreview`) |
| Widget moods (static sticker poses, no rig) | rules in `ios/Shared/PipMood.swift`; poses in `ios/MivuWidgets/Assets.xcassets/Pip*.imageset`, copied by `design-system/mivu/stickers/widget.py` |
| Timings | `MivuMotion.swift` |
| Semantic poses, priority, submission/receipt deduplication | `CompanionPresentation.swift` |
| Playback, moment mapping, idle, gaze, taps | `CompanionRuntime.swift` |
| Native mount, caption, fallback, keyboard sizing | `CompanionView.swift` |
| Eligibility | `MotionPolicy.swift` |
| Surface context and accepted/durable signals | `ios/Mivu/Diary/TodayView.swift`, `DiaryViewModel.swift`; `ios/Mivu/Coach/CoachView.swift`, `CoachViewModel.swift` |
| Future characters and persisted selection | `CharacterCatalog.swift`, `CompanionSelection.swift` |
| Android 3D: mesh, gestures, stills and check fixture | `android/app/src/main/assets/pip/`, `pip_live_*` drawables, `fixtures/pip-live/`; written from the iOS source by `model/build.sh android`, never by hand |
| Android 3D: skeleton, springs, gesture data | `pip/PipFigure.kt`, `PipLiveMotion.kt`, `PipLiveLibrary.kt`: line for line ports of `PipFigure.swift` and `PipMotion.swift`; change both |
| Android 3D: drawing | `pip/PipRenderer.kt`, `assets/pip/*.vert` and `*.frag`: ports of `PipRenderer.swift` and `PipShaders.metal`; change both |
| Android 3D: thread, pace, rest, whether this phone gets him | `pip/LiveBody.kt`, `PipStage.kt` |
| Android 3D: numbers on a real phone | the `check` build: `android/app/src/check/` |
| Android flat rig: art, asset, gesture fixture | `design-system/mivu/characters/pip/rig/`, `fixtures/pip/gestures.json`, `android/app/src/main/java/com/yakov103/mivu/pip/PipRigAsset.kt`, `PipAssets` in `PipCompanion.kt` |
| Android flat scene and drawing | `pip/PipRigScene.kt`, `PipRig.kt` |
| Android flat motion | `pip/PipMotion.kt`, `PipPose.kt` |
| Android moments, idle beats, timings (both Pips) | `pip/PipGestures.kt`, `PipIdleScheduler.kt`, `MivuMotion.kt` |
| Android runtime and presentation (both Pips) | `pip/CompanionRuntime.kt`, `PipBody.kt`, `CompanionPresentation.kt`, `PipCompanion.kt` |
| Android policy | `pip/MotionPolicy.kt` |
| Android preview (debug only) | `android/app/src/debug/java/com/yakov103/mivu/PipRigPreviewActivity.kt` |

## Make the change at its owner

Keep Pip the same orange fox as `reference.png` and `storyboard.png`, readable at 40, 64, 88
and 200 pt. Gestures are data in `PipGestureLibrary`; the tests and the preview pick a new
entry up by themselves. Key poses only: springs, ears, tail and scarf are `PipMotion`'s.
After changing the model or a whole stance, run `model/build.sh`; after changing only a gesture, `model/build.sh android`,
so Android gets it too. Judge motion from strips
of frames (`build.sh strip`) and then in the app, never from one screenshot.

Priority: policy > recovery > typing > fresh success (including affection and habit
moments) > processing > tap/pat > greeting > idle beats > rest. Never celebrate or
comment on food amounts; no confetti, points or streak counters.

Accepted submission starts before the first data await; saved feedback follows
durable local capture. Neither blocks data work. Background persistence locks do
not imply a user gesture: untouched Today must stay resting during empty recovery.

Honor hidden/covered/background state, Reduce Motion, Low Power Mode and serious or
critical thermal state: show the static pose, with no display link and no timers
(the idle scheduler stops too). Cancel obsolete feedback. Pip stays
`accessibilityHidden(true)`; native text carries status, and tap/pat are decorative.
Preserve profile isolation and receipt identity.

Pip remains the only launch character. When another character is requested, extend
the catalog/selection contract with unique IDs, supported schema and fallbacks;
retain unknown-ID fallback to Pip and one-item chooser suppression.

## Finish with evidence

Follow the verification recipe for the changed owner. Review compact and full-size
native pixels in both appearances (`-PipRigPreview`). Update provenance
in `asset-manifest.json` for changed assets, and record the tested revision,
environment, counts and limits. Historical reports and recordings do not establish
current native or hardware performance. Documentation-only edits need link/skill
validation, not a rebuild.
