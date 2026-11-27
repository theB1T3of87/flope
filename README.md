# Live2D Vtuber Studio

An Android Live2D VTuber companion that renders an imported Cubism model in a floating overlay above other apps.

## Features

- Native Live2D Cubism rendering through the Cubism SDK for Native 5 R5.
- Import and switch between user-provided `.model3.json` models.
- Floating overlay with touch interactions, movement, animations and expressions.
- Front-camera face tracking using the native MNN pipeline from [Voine/VirtualFaceCapture-MNN](https://github.com/Voine/VirtualFaceCapture-MNN), with 478 facial landmarks, head pose, ARKit-style blendshapes, calibration and smoothing.
- Face tracking and Cubism rendering are separate: the MNN tracker emits values and the existing native Cubism bridge continues to render the model.
- Local face processing; camera frames are not saved or uploaded by the app.

## Face tracking

The app uses the upstream `PipelineFaceTracker` API from the pinned VirtualFaceCapture-MNN revision. That pipeline owns Camera2 capture, MNN-based face detection/landmark inference, and OpenSeeFace-style post-processing. The app's `FaceTrackingController.kt` is only an adapter: it maps the upstream head pose and ARKit blendshapes to the existing `FaceTrackingData` contract consumed by `Live2DRenderer`.

The integration intentionally uses `PipelineFaceTracker` directly rather than the upstream `FaceCaptureEngine` facade: in the pinned upstream revision, the facade's `pushFrame()` methods are not implemented yet. This avoids the incomplete API while preserving the upstream working camera pipeline.

See [docs/FACE_TRACKING.md](docs/FACE_TRACKING.md) for the pipeline, parameter mapping and build setup.

## Build

Requirements:

- JDK 17+
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- CMake `3.22.1`

The MNN native binaries in the pinned upstream revision currently target `arm64-v8a`; the app build is configured accordingly.

Before building locally, check out the pinned face-capture source:

```bash
mkdir -p third_party/VirtualFaceCapture-MNN
git -C third_party/VirtualFaceCapture-MNN init
git -C third_party/VirtualFaceCapture-MNN remote add origin https://github.com/Voine/VirtualFaceCapture-MNN.git
git -C third_party/VirtualFaceCapture-MNN fetch --depth 1 origin 066919cb53bcb055a2fd0225fd8442da29487b37
git -C third_party/VirtualFaceCapture-MNN checkout --detach FETCH_HEAD
./gradlew :app:assembleDebug
```

GitHub Actions performs this pinned checkout automatically and builds both Debug and Release APKs. The APKs are uploaded as the `Live2D-Vtuber-Studio-APK` artifact.

## SDK notices

The Cubism SDK files retain their upstream license and notice files under `FoxGirlSupremacy/CubismSdkForNative-5-r.5/`. The default Hiyori model remains subject to Live2D's sample-model terms. The face-capture dependency is Apache-2.0 and is checked out at the exact revision recorded in the workflow.

## License

Project code is under the MIT License; see [LICENSE](LICENSE). Third-party SDKs, libraries and sample assets retain their own licenses.
