# Animation regeneration and verification

Run commands from the repository root. Use `rtk` for verbose commands when
available (`rtk proxy` can wrap tools it does not specialize). Use Headroom for
large context when available. Keep native jobs serial; do not contend for a
simulator or change global defaults while another job is using them.

## Regenerate only when authoring changes

`model.py` is the source; `pip.mesh` and the still pictures are generated. Commands and
when to run them: [model README](../../../../design-system/mivu/characters/pip/model/README.md).
Compare Pip beside `reference.png` and `storyboard.png` at 40, 64, 88 and 200 pt.

`design-system/mivu/characters/pip/asset-manifest.json` is separate provenance; the builder
does not refresh it. After intended changes, update the SHA-256 and byte entries.

## Choose checks for the changed owner

Tests live in `ios/MivuTests/` unless specified otherwise.

| Change | Useful checks |
|---|---|
| Mesh, shaders, renderer, motion | `PipRigViewTests` |
| Android 3D: motion, gestures | `PipLiveMotionTest` (against numbers written by the iOS code) |
| Android 3D: drawing, rest, fallback | `PipRendererTest`, `PipCompanionTest` on a device; `-e pipStrips saved,patted` writes the same sheet as `build.sh strip` |
| Android `pip.svg` / `rig/build.py` | `rig/test_rig.py` |
| Gestures, moment mapping | `PipGestureTests` and `PipRigViewTests` (both cover every library entry) |
| Idle beats | `PipIdleSchedulerTests` |
| Runtime playback, interruption, gaze, policy | `CompanionRigRuntimeTests`, `CompanionMountTests`, `CompanionSurfaceTests` |
| Accepted input versus durable save/review, priority | `CompanionPresentationTests`, `CompanionReceiptTests`, `DiaryCompanionMomentTests`, `CoachReceiptFeedbackTests`, `CompanionRootIntegrationTests` |
| Eligibility or fallback policy | `MotionPolicyTests`, asset and mount tests |
| Character catalog/selection | `CharacterCatalogTests`, `CompanionSelectionTests`, `CompanionAssetTests` |
| Screens, keyboard, focus, text size | `ios/MivuUITests/CompanionUITests.swift` and affected Coach/Diary journeys |

For visual review launch the app with the `-PipRigPreview` argument (it shows
`PipRigPreview`: every gesture, gaze, turn and idle beat at shipping sizes in both
appearances). For regressions, reproduce at the relevant layer before changing
behavior. `CompanionRootIntegrationTests.untouchedTodayKeepsBreathingDuringAnEmptyBackgroundCoachRefresh`
exercises the actual shared persistence lock.

Use **XcodeBuildMCP**, not direct native build/simulator commands. Discover the
installed CLI and actual available destinations before running:

```sh
xcodebuildmcp --help
xcodebuildmcp simulator-management list
xcodebuildmcp simulator test --help
```

Example focused renderer run, after confirming that simulator name is available
(adapt it to the selected destination; explicit arguments avoid stale defaults):

```sh
xcodebuildmcp simulator test \
  --project-path "$PWD/ios/Mivu.xcodeproj" \
  --json '{"scheme":"Mivu","simulatorName":"iPhone 18 Pro","useLatestOS":true,"extraArgs":["-parallel-testing-enabled","NO","-disableAutomaticPackageResolution","-onlyUsePackageVersionsFromResolvedFile","-only-testing:MivuTests/PipGestureTests"]}' \
  --output json
```

Replace the `-only-testing` entry with the relevant suite(s). A single-test
`-only-testing` filter (and Swift Testing method selectors) can silently run
**zero tests** without failing the build; prefer
suite selectors and confirm discovered cases and nonzero result counts. XCTest
methods use the `test` prefix shown in source. Parse both tool error status and
the result summary: a successful shell exit alone is insufficient evidence.

Follow the root instructions and `docs/development/ci-cd.md`: run only the
new/changed test or its owning suite plus directly affected callers. Do not
repeat unchanged passing checks or run all units on every edit/PR. Add
the 120-second smoke runner and directly affected UI journeys after screen or
navigation changes. Reserve the full `Mivu` plan for releases, broad regressions
or an explicit request. Local push-hook units and Linux checks do not replace UI
acceptance. Do not rerun native tests for documentation-only changes.

## Inspect actual motion

Look at the running app, light and dark, in dense frame strips: onset, peak, settle
and joins, intact paint, planted feet. Watch at original speed: screenshots alone
cannot establish smooth pacing. Switch tabs back and forth and check frame by frame
that no still or blank picture flashes.

Leave Today untouched long enough to see him idle. Exercise Coach typing, accepted submit,
durable save, review, recovery, interrupted feedback, rapid tabs and reattachment.
Check largest text, composer reachability and retained keyboard focus. Verify
policy/static fallbacks and expired/cancelled reactions do not replay after load,
foregrounding or character changes.

Keep fixture/profile flags confined to isolated simulator data. Physical-device
builds use existing data and no fixture arguments. Build, install and launch are
separate observations; if locked, retry launch after unlock instead of rebuilding.
Device deployment or PR updates still require authorization from the active task.

## Record the result

Put new evidence under `docs/verification/` with source revision, destination/OS,
named tests, passed/failed/skipped counts, result-bundle location, asset hash,
screens/recording references and unresolved gates. Keep large local recordings
outside Git and link their usable local location in the user handoff.

The [idle/Coach report](../../../../docs/verification/2026-10-17-pip-idle-and-coach.md)
shows an example with native screenshots and explicit revision boundaries. It is
historical evidence, not a reusable assertion that later changes pass. Preserve
earlier failed full-UI runs until a new complete run establishes a new result.
Do not infer physical frame pacing, energy or thermal behavior from simulator
capture FPS or a successful launch; measure those on hardware when in scope.
