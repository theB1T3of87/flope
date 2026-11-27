# Face tracking — Live2D Vtuber Studio

## Active implementation

The active tracker is the `PipelineFaceTracker` class from the pinned upstream project [Voine/VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN), revision `066919cb53bcb055a2fd0225fd8442da29487b37`.

The upstream pipeline owns the front Camera2 capture and runs separate MNN stages for face detection and 478-point landmark inference. Its OpenSeeFace-style post-processing estimates head pose, extracts ARKit-style facial blendshapes, calibrates a neutral baseline and applies temporal smoothing. The application consumes the tracker's paired `onFaceCaptureFrame` callback.

The app intentionally does not use the upstream `FaceCaptureEngine.pushFrame()` facade in this revision: its public `pushFrame` methods still throw `UnsupportedOperationException` in version 0.1.0. `PipelineFaceTracker` is the functional direct API and owns its Camera2 input.

## Integration boundary

`app/src/main/java/com/foxgirlsupremacy/companion/FaceTrackingController.kt` is the adapter between the tracker and the app. It does not implement camera capture or face inference. It converts the upstream `ARKitBlendShapes` and `HeadPoseData` into the existing `FaceTrackingData` object.

`Live2DRenderer` and the Cubism Native renderer are unchanged. They continue to receive normalized values through `NativeCubismBridge.nativeSetFaceTrackingData`. The MNN dependency therefore replaces only the tracking pipeline, not the Live2D renderer.

## Parameter mapping

| Upstream signal | Existing app value | Cubism target |
|---|---|---|
| Relative head yaw | `angleX` | `ParamAngleX` |
| Negative relative head pitch | `angleY` | `ParamAngleY` |
| Negative relative head roll | `angleZ` | `ParamAngleZ` |
| `1 - eyeBlinkLeft/Right` | `eyeLOpen / eyeROpen` | `ParamEyeLOpen / ParamEyeROpen` |
| Average eyeLookIn/Out | `gazeX` | `ParamEyeBallX` |
| Average eyeLookUp/Down | `gazeY` | `ParamEyeBallY` |
| `jawOpen` | `mouthOpen` | `ParamMouthOpenY` |
| Average smile minus average frown | `mouthForm` | `ParamMouthForm` |

The adapter preserves the parameter contract already used by the app. Sensitivity is applied to head angles, and the app's smoothing preference is applied to the incoming values after the upstream processing stage.

## Calibration and diagnostics

The existing **Calibrate neutral pose** action increments a persisted revision. The adapter detects that revision and calls `PipelineFaceTracker.resetAdaptiveBaseline()`. The existing parameter inspector continues to show the values forwarded to the Cubism bridge and the callback FPS.

The upstream tracker currently emits face results when landmarks are available. If a face is lost, the last rendered pose may remain until another result or the tracker is stopped; explicit lost-face timeout handling can be added after device testing.

## Build requirements

- JDK 17+
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- CMake `3.22.1`

The upstream native inference binaries are currently `arm64-v8a` only. The adapter disables the tracker's direct-YUV queue path because its queued plane buffers can outlive the Camera2 `ImageReader` callback; the RGB staging path copies the frame before the source image is closed. The CI workflow checks out the exact upstream revision into `third_party/VirtualFaceCapture-MNN` before Gradle configures the included modules. Local builds must perform the same checkout; see the root README.

## Verification

A successful GitHub Actions build verifies Gradle configuration, Kotlin compilation, native CMake compilation and APK packaging. It does not verify camera permission behavior, front-camera orientation, tracking quality or the parameter response of every imported Cubism model. Those still require testing on a physical Android device.
