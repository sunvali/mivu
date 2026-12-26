# Pip's 3D model (iOS and Android)

`model.py` describes Pip as solid shapes, melts them into one skin, paints it by position and binds it to a
skeleton. It writes `ios/Mivu/Resources/Characters/pip/pip.mesh`. Never edit the mesh by hand.
Android has its own copies, written by the same script; it never reads anything under `ios/`.

The same skin is sculpted four times: upright, on all fours, sitting and curled up. The app blends between them, so
a haunch is a real haunch and not a bent standing leg. `stand.txt`, `sit.txt` and `sleep.txt` hold the bones of the
last three; they are written from the poses in `PipGesture.swift`.

```sh
python3.12 -m venv .venv && .venv/bin/pip install numpy scipy scikit-image   # once, at the repo root
design-system/mivu/characters/pip/model/build.sh                         # mesh and still pictures, about a minute
design-system/mivu/characters/pip/model/build.sh strip /tmp/pip.png saved patted   # twelve moments of each gesture
design-system/mivu/characters/pip/model/build.sh android                 # only Android's copies: mesh, gestures as data, stills, test fixture
```

Run `build.sh` after changing `model.py`, or `.standing`, `.sitting` or `.asleep` in `PipGesture.swift`. It also redraws
the still pictures in `Assets.xcassets/Companion/Pip`. They show the live Pip's own resting frame, so nothing moves
when he takes over from one; a change to `PipRigView.frame(for:)` must be repeated in `main.swift` and in
Android's `PipStance`. Run `build.sh android` after any change to a gesture. The Android part needs `cwebp` (Homebrew `webp`).

The mesh must stay under 65,536 vertices. Its layout is documented at `PipRenderer.init`, and the joint order at `PipJoint`.
Eyes, mouth, blush and shading are not in the mesh: `PipShaders.metal`, and `pip.frag` on Android, paint them from the pose.
