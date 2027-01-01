# Android camera startup

Reported on Pixel 10, Android 17, 0.3.1. Rebuilding 7af0f109 produced the identical R8 map ID
`b43f0973da010c4b23de4ee2302d80fbe978942531fa0833fa7bbe233a937e55`.
Retrace maps the first two frames to PhysicalCameraInfoAdapter.getIntrinsicZoomRatio:108
and CoachCameraScreen:153. CameraX 1.6.2 throws UnsupportedOperationException unconditionally
there. Use logical zoom shortcuts within the reported range. Flash and zoom are optional.

Tested 3214cdb24f449fbb56c9d8cd822b8ad11e96bd49 on the Mac with Android Studio JBR.
CameraControlsTest.unsupportedCameraCapabilityIsOptional failed before the guard.
666 JVM tests passed including zoomShortcutsRespectLogicalCameraRange. Lint completed with
0 errors, 83 warnings and 1 hint. Release APK SHA-256
`fa171d11b2124c1564443734c9c2cdf51f4159edf2b1405065e2e65fc8ba954c`.

- Mivu_APK_Dec29, Android 17 API 37. Matching signer, update installed over 0.3.1.
  Coach > Add photos > shutter returned one draft photo. Retake replaced it.
  Another capture produced two photos. No app crash in the crash buffer.
- Mivu_API37, Android 17 API 37. CoachCameraTest 8 passed, pinchZoomsTheViewfinder
  skipped because the virtual camera cannot zoom. CameraControlsUiTest 6 passed.
- Physical Pixel 10 and second handset, actual zoom, focus and flash remain blocked.
