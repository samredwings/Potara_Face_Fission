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

## Verification status

**Status:** Implementation applied; build and runtime verification are pending.

Static source inspection of the prepared tree confirms:

- No NSFW model handle or load call remains in `ffpipe.cpp`.
- No NSFW required-model mapping remains in `ModelPaths.kt`.
- MainActivity no longer adds NSFW models to required preflight or Settings rows.
- ModelDownload filters classifier artifacts from the manifest.
- Existing Kotlin/JNI compatibility entry points remain present.

Not yet verified:

- Kotlin compilation.
- C++/JNI compilation and symbol linkage.
- Android debug APK build.
- Runtime initialization on a QNN device.
- Image, video, batch, remote API, and live-camera regression tests.

Run the commands in [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md), then follow the
acceptance matrix in [DEVELOPMENT_ROADMAP.md](DEVELOPMENT_ROADMAP.md).
