# 3D Pip on Android

Goal: the live 3D Pip of iOS (#229, #251) on Android's Today, Coach, Progress and setup, without making the app slower,
warmer or hungrier than the flat Pip. The flat Pip stays as the fallback.

## Which renderer

| Option | Cost | Verdict |
| --- | --- | --- |
| **Our own small OpenGL ES 3.0 renderer** | The iOS mesh (1.5 MB in the download) and a few hundred lines of Kotlin. No library, no native code, so nothing to keep 16 KB aligned. | **Chosen** |
| Filament (Apache 2.0) or SceneView on top of it | About 2 to 4 MB of native code per processor type, slower first start. His face is painted by a shader and his body blends four sculpted skins, so both need custom materials and a mesh converter anyway. | The engine would do only the easy part |
| Vulkan | Needs the NDK and our own swapchain; no gain for one draw call. | No |
| Unity, Godot | Tens of MB. | No |
| Recorded video or image frames | Cannot look at the person, blend or react mid-gesture; several MB per gesture. | No |
| Compose `Mesh`/AGSL | API 34 and no depth buffer; we support API 31. | No |

What was questioned:

- **Copying iOS's pace.** iOS breathes at 30 frames a second for as long as he is on screen. The request for Android is that
  he draws nothing at rest, so here he breathes for a few seconds after anything happens, settles, and then draws only
  while an idle beat (a blink, a glance, a stretch) plays. This is a deliberate difference from iOS.
- **Porting 600 lines of gestures to Kotlin.** They are data. `model/build.sh` writes them from the Swift source to an
  Android asset next to the mesh, so the two apps cannot drift. A fixture written by the iOS code checks the Kotlin springs.
- **`SurfaceView`.** Cheapest to show, but it cannot be clipped, faded or drawn under other content. `TextureView` can.
- **Keeping the flat Pip.** Required: animations turned off, old graphics, a slow phone and any graphics error land on it.

## How it works

- `PipFigure`, `PipLiveMotion`: Kotlin ports of the iOS skeleton and springs, plain code with no Android in it.
- `PipRenderer`: one graphics thread and one GL context for the process. All movement and drawing happens there, so the main
  thread only shows the finished picture.
- `CompanionRuntime` stays the one place that decides what he does and drives a `PipBody`: `FlatBody` or `LiveBody`.
- Until his first frame is ready a still picture of the same resting frame is shown, so nothing blinks or jumps.
- Pace: gestures at the screen's rate; loops and breath 30 a second; asleep 20; nothing at rest, hidden, covered or in the background.
  Battery saver or a warm phone: gestures 30, breath 20 and a quicker rest. A hot phone (severe): one held pose.
- First run of a version: a short check off screen draws a few frames and times them. Too slow, no OpenGL ES 3.0, a low-memory phone, an
  error, or a crash during that check mean the flat Pip. The answer is remembered, so later starts skip the check.

## Numbers

Release-like build (minified, compiled ahead of time) on `Mivu_API37`, Apple M5 Pro host. The flat column is `1afb9b46`.

| What | Flat Pip | Target for 3D |
| --- | --- | --- |
| Cold start, median of 9 | 78 ms | within 10 ms |
| Late frames while scrolling Today | 8.9 % | no more than flat, within run-to-run noise |
| Frame time while scrolling, 50th / 95th | 17 / 21 ms | no more than 2 ms above flat |
| Pip's own work per frame, 95th | not separate | emulator: under 4 ms. Mid-range phone: under 8 ms with the GPU |
| Frames drawn at rest | 60 a second, always | 0 between idle beats; under 20 a second on average |
| Processor at rest on Today | 114 ms a second | under half of flat |
| Memory (PSS) after scrolling | 65 MB | no more than 30 MB above flat |
| Download | 15.4 MB APK | no more than 3 MB above flat |

An emulator borrows the Mac's graphics chip. It can show extra work, dropped frames and leaks, but not a phone's graphics speed, heat or battery.
Those need the five-minute phone check, which ships as a separate test app.

## Steps

1. Write the Android assets (mesh, gestures, stills) and the check fixture from `model/build.sh`.
2. Port the skeleton and springs; test them against the fixture.
3. Renderer and shaders; compare pictures with the iOS renderer.
4. `PipBody`, the live body, pacing, rest, fallback; move the four screens to it.
5. Measure against flat. Stop and report if a target cannot be met.
6. Phone check build, emulator checks, docs, parity, reviews, PR.
