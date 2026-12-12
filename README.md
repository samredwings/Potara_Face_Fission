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
- As of 2026-12-12, **153 Python regressions**, **67 Kotlin/Robolectric tests**, Android
  lint (0 errors), Release Kotlin compilation, R8/resource shrinking, an Android ARM64
  JNI/pipeline compile-only build, and native buffer-boundary tests pass. The latest BFS
  mode/schema contract and local model-manifest SHA pin were rechecked. **realme C71
  validation, physical-device memory/thermal and face-output quality measurements, and
  QNN/HTP inference remain pending**. This workspace does not contain the ignored staged
  NCNN Android archive or proprietary QAIRT/QNN SDK, so no new complete APK build is
  claimed for this audit pass.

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
