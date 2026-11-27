# Face tracking — Live2D Vtuber Studio

## Active implementation

The active camera path is `app/src/main/java/com/foxgirlsupremacy/companion/FaceTrackingController.kt`. It was replaced with a focused CameraX + Google MediaPipe Tasks Vision Face Landmarker pipeline. Camera capture, asynchronous inference, result mapping, neutral-pose calibration, smoothing and lifecycle cleanup are separated into explicit stages.

The controller requests one face in LIVE_STREAM mode and enables blendshapes plus the facial transformation matrix. It does not mirror the front-camera input, so MediaPipe's subject-relative Left/Right blendshape labels remain consistent. CameraX uses KEEP_ONLY_LATEST and a single in-flight inference guard to avoid stale-frame queues.

## Parameter mapping

| MediaPipe signal | Cubism parameter |
|---|---|
| Relative facial transformation matrix | `ParamAngleX`, `ParamAngleY`, `ParamAngleZ` |
| `eyeBlinkLeft`, `eyeBlinkRight` | `ParamEyeLOpen`, `ParamEyeROpen` |
| `eyeLook*` blendshapes | `ParamEyeBallX`, `ParamEyeBallY` |
| `jawOpen` | `ParamMouthOpenY` |
| `mouthSmile*`, `mouthFrown*` | `ParamMouthForm` |

Cubism also receives `ParamBodyAngleX` as a derived head-angle value. Values are applied after motion and physics updates in the native model update loop. Models must contain the corresponding parameter IDs for a movement to be visible.

## Live parameter inspector

The Behavior section has an **Inspect tracking parameters** screen. It polls the actual values published by the active tracking controller and displays head, eye, gaze and mouth parameters, plus detector state and measured callback FPS.

The inspector includes two persisted controls:
- Sensitivity: scales head rotation output (0.5–2.0).
- Smoothing: controls interpolation response (0.1–0.9).

**Calibrate neutral pose** increments a persisted calibration revision. The next MediaPipe result captures a fresh neutral rotation reference without restarting the camera service.

## Diagnostics and verification

The inspector values confirm what the Android tracking controller sends to the Cubism bridge; they do not independently prove that a specific imported model contains every parameter. Missing Cubism parameter IDs are reported by the native renderer log.

Runtime behavior still needs to be tested with the front camera and the user's actual Live2D model. CI compilation is not a substitute for a physical-device camera test.

## Android permissions and build

The face-tracking switch requires CAMERA permission. The foreground overlay service declares camera and special-use foreground-service types. Android may restrict camera use if the foreground service is started from a disallowed background state.

Build requirements: JDK 17+, Android SDK Platform 35, NDK 26.3.11579264 and CMake 3.22.1.

```bash
./gradlew :app:assembleDebug
```

Expected output: `app/build/outputs/apk/debug/app-debug.apk`.
