# Pip authoring handoff

Pip is the orange fox with a cream muzzle, chest and tail tip, brown eyes and
paws, and a teal scarf. `reference.png` records identity, `context.png` records
screen composition, and `storyboard.png` is the painted pose reference. iOS renders Pip
live in 3D; Android renders the older layered vector rig.

## Source and outputs

| Platform | Source | Output |
| --- | --- | --- |
| iOS | [`model/`](model/README.md) | `pip.mesh` and the still pictures in `Assets.xcassets/Companion/Pip` |
| Android | [`rig/`](rig/README.md) | `android/app/src/main/assets/pip/pip-rig.json` |

Never hand-edit an output. iOS motion lives in Swift under `ios/Mivu/Design/`; the contract is in [`MOTION.md`](MOTION.md) and
the recipe is [adding a gesture](../../../../.agents/skills/mivu-animation/references/adding-a-gesture.md). Review changes on a
simulator with the `-PipRigPreview` launch argument.

## Provenance

`asset-manifest.json` records source and generated asset hashes and byte sizes.
It is not refreshed by the builder: update it after intended changes. Historical
validation blocks describe the retired Lottie pipeline and are not current
evidence. Current native results are recorded under `docs/verification/`.
