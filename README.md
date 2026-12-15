# Potara Face Fission

Potara Face Fission is an Android on-device face-swapping application based on
[FaceFusion Mobile](https://github.com/AbrahamPaulJ/facefusion-mobile).

## Current project state

- Complete Android project source is under [`work/android/`](work/android/).
- Imported from upstream commit `afe1467e4c50c05c401283caedd3795d9d2d88d1`
  (2026-10-21). See [source inventory](docs/SOURCE_INVENTORY.md).
- The obsolete NSFW/content-classification model is no longer a required dependency
  of the core face-processing pipeline. See
  [content-classification removal](docs/CONTENT_GATE_REMOVAL.md).
- Kotlin/JNI compatibility seams remain so existing app paths keep their interfaces.
- As of 2026-12-15, the current main commit is `b144918feea6d15412f7c1cedae77f5bae7d1c4a`. Android CI and CPU ARM64/Vulkan ARM64 APK workflows passed for that commit. The recorded test strategy reports **154 Python regressions**, **68 Kotlin/Robolectric tests**, lint with 0 errors, Release Kotlin compile/resource shrinking, an ARM64 native compile-only job and native buffer-boundary tests. See [testing strategy](docs/TESTING_STRATEGY.md) and [upgrade progress](docs/UPGRADE_PROGRESS.md).
- Core Image Swap, Video Swap and Live code paths exist. Batch processing has a service, pause/resume/cancel controls and durable job-manifest groundwork, but single-video conversion is not yet background-owned and interrupted clips restart from the beginning. The original/result slider UI exists, but its two frames are not yet synchronized during conversion.
- The unified Library, removal of promotional About content, selectable launcher icons and final disabled-feature gating remain in the implementation plan. Physical-device inference, video/background/recovery acceptance, memory/thermal measurements and QNN/HTP validation must not be inferred from CI builds. See [implementation plan](docs/IMPLEMENTATION_PLAN.md).

## Build

See [Android build instructions](docs/BUILD_INSTRUCTIONS.md) and
[`work/android/BUILDING.md](work/android/BUILDING.md).

Basic commands:

```sh
cd work/android
./gradlew :app:assembleDebug -PcpuOnly=true
./gradlew :app:testDebugUnitTest -PcpuOnly=true
```

The standard native build requires JDK 17, Android SDK platform 35, build tools 34.0.0,
NDK 27.2.12479018, CMake 3.22.1, and a locally installed Qualcomm QAIRT/QNN SDK.
Proprietary QNN headers and runtime libraries are not stored in this repository. A separate
CPU-only APK can be built without the Qualcomm SDK or Vulkan by staging an Android arm64
ncnn CPU archive and running `./gradlew :app:assembleDebug -PcpuOnly=true`; see
[CPU-only build instructions](docs/BUILD_INSTRUCTIONS.md#cpu-only-android-build-no-qualcomm-sdk-no-vulkan).

## Development rules

- Keep all changes on `main`. Do not create branches or force-push.
- Inspect the current source and trace callers before editing.
- Preserve face detection, alignment, swapping, and the existing app workflows.
- Do not commit model weights, proprietary SDK files, signing keys, or user media.
- Record actual build/test output. Do not claim a build or device test passed unless it ran.

## Consent and licensing

Use this software only with the informed consent of every person whose likeness is
used. The upstream FaceFusion/OpenRAIL-AS licence carries use restrictions, including
a prohibition on using real people's likenesses without consent. Review that licence
and every model's separate terms before use or redistribution.

The upstream README and FaceFusion model catalogue identify different terms for
individual weights. There is no single blanket model licence; see the detailed
[license audit](docs/LICENSE_AUDIT.md). Model weights are not bundled here.

## Project documentation

- [Development roadmap](docs/DEVELOPMENT_ROADMAP.md)
- [Implementation plan and current feature status](docs/IMPLEMENTATION_PLAN.md)
- [Source inventory and Dropbox comparison](docs/SOURCE_INVENTORY.md)
- [Content-classification removal](docs/CONTENT_GATE_REMOVAL.md)
- [Build instructions](docs/BUILD_INSTRUCTIONS.md)
- [Upstream source, attribution, and licensing](docs/UPSTREAM_SOURCE.md)
- [License audit and model-specific terms](docs/LICENSE_AUDIT.md)
- [Third-party attribution notice](NOTICE.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Model management](docs/MODEL_MANAGEMENT.md)
- [Testing strategy](docs/TESTING_STRATEGY.md)
- [Performance report](docs/PERFORMANCE_REPORT.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
- [Changelog](docs/CHANGELOG.md)
- [Development escalation protocol](docs/ESCALATION_PROTOCOL.md)
