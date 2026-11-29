# Content-classification dependency removal

## Objective

Remove the NSFW/content-classification model as a mandatory dependency of face processing
while preserving face detection, face alignment, face swapping, image/video/live
orchestration, and the existing Kotlin/JNI call interfaces.

This change does not remove the requirement to obtain informed consent from every person
whose likeness is processed. See [UPSTREAM_SOURCE.md](UPSTREAM_SOURCE.md).

## Implementation applied

### Kotlin compatibility

- `ContentGate.kt` is now an inert compatibility shim.
- `inspectStill` and `inspectClip` return ALLOW without reading image pixels, decoding
  video, sampling frames, or loading a model.
- `THRESHOLD` and `QUANTISED_BIAS` remain as compatibility constants for existing callers.
- `message`, `messageEnglish`, `analyze`, `lastScore`, `isAllowed`, `warmup`, and
  `release` remain harmless compatibility methods.
- The duplicate Dropbox `ContentGate_1.kt` was not added to the source set.

### Native pipeline and JNI

- Removed the NSFW model handle from the native model inventory and resource-release lists.
- Removed mandatory `nsfw` / `nsfwq2` loading from `Pipeline::init`.
- Removed the content-classifier model from native model execution probes.
- Removed the classifier preprocessing and inference implementation.
- Removed native swap/enhance/edit/animate guards that required a previous classifier verdict.
- `Pipeline::checkContent` remains as a compatibility seam and returns ALLOW with score 0.
- `contentGateIsQuantised()` remains ABI-compatible and returns false.
- JNI compatibility endpoints remain so Kotlin declarations do not need to change in lockstep.

### Model management and UI

- `ModelPaths.filesFor` no longer maps NSFW model names.
- `ModelPaths.missing` now checks only the face detector, landmark model, face recogniser,
  and currently selected swapper.
- `ModelDownload` excludes every manifest file whose local filename starts with `nsfw`
  from both bulk-required and explicit download requests.
- Removed NSFW-specific pinned hashes and validation.
- Removed the content-checker rows and missing-model requirement from MainActivity's model
  inventory and run-time preflight.
- Updated Settings and build comments to describe the current behavior accurately.

### Processing call sites

- `MainActivity` no longer calls `ContentGate.inspectStill`, `inspectClip`, or message helpers.
  This covers source registration, preview frames, player warm-up, video runs, portrait/photo
  processing, batch setup/items, and the native self-test path.
- `PreviewEngine.ensureReady` no longer accepts a classifier callback. Prepared source bitmaps
  are no longer retained after conversion into native source slots.
- `ApiServer` no longer runs classifier checks or emits classifier-specific HTTP 403 responses
  for source, still, or video uploads. Image decoding, native face detection, no-face errors,
  model checks, and pipeline serialization remain in place.
- The `ContentGate.kt` file remains intentionally present because `app/build.gradle.kts` uses
  its presence to retain the stable application ID and release label. It is an inert shim, not
  a processing dependency.

### Compatibility seams retained

- `NativePipe.contentGateIsQuantised()` remains declared for JNI compatibility and returns
  false. The `liveFrame` threshold argument remains in the ABI; native `checkContent` returns
  ALLOW with score 0 and does not load or execute a classifier model.
- The legacy live-gate result types remain in `LiveEngine` for older callers. The main UI does
  not configure a gate threshold and no longer interprets classifier verdicts as app workflow
  decisions.

## Verification status

**Status:** Classifier-removal call-site cleanup is applied and Kotlin compilation is verified;
full native/APK and device verification remain blocked on missing proprietary/build inputs.

Verified on the remote Android build host on 2026-11-29:

- Four Python source-regression checks pass: no classifier calls in `MainActivity` or
  `ApiServer`, no preview classifier callback, and the retained `ContentGate` shim returns
  ALLOW without reading image pixels.
- `./gradlew :app:compileDebugKotlin -x qnnStage --no-daemon` succeeds.
- `./gradlew :app:test -x qnnStage --no-daemon` succeeds; Gradle reports no Kotlin/Java unit
  test sources for either build variant.

Still blocked or not run:

- Full C++/JNI compilation and APK assembly: `:app:qnnStage` fails because the QAIRT/QNN SDK
  header `QnnBackend.h` is absent. The build asks for `QNN_SDK_ROOT` pointing at an extracted
  QAIRT SDK. Android CMake 3.22.1 is also not installed on this host.
- Installation and runtime tests on a QNN device or emulator.
- Image, video, batch, remote API, and live-camera end-to-end regression tests.

Run the commands in [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md), then follow the
acceptance matrix in [DEVELOPMENT_ROADMAP.md](DEVELOPMENT_ROADMAP.md).
