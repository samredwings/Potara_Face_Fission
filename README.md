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
- The current `main` snapshot is `98fdfaaff80c72129e4f00fd0db7cd094028987f` (`0.10.2`, versionCode `141`). Android CPU/JVM, NCNN CPU APK, and NCNN Vulkan APK workflows all passed on that exact commit (runs `53171248029`, `53171260811`, and `53171267521`). The CPU and Vulkan debug APKs were produced and verified; physical-device acceptance and signed-release validation remain open.
- The NCNN CPU APK workflow is CPU-only and hybrid-online-capable. `-PofflineOnly=true` explicitly disables hosted processing and LAN access; CPU inference does not imply the network features are closed.
- The Android application ID and source namespace are now `com.potara.facefission`; this identity will install separately from legacy `com.facefusion.mobile` apps, whose private data does not transfer automatically.
- The [local workflow automation plan](docs/WORKFLOW_AUTOMATION_PLAN.md) records the current VideoJobAgent/batch gaps, the intended file-driven CPU/hosted coordinator, and the Hugging Face video integration gate.
- Automated host checks and source/UI regressions are in CI scope. Physical RMX5303 still/video, Live, batch, memory/thermal and image-quality acceptance remain open.
- Vulkan builds now use the isolated `.dev.debug` package identity rather than attempting to replace the 0.9.56 stable debug install. Native Vulkan assembly is not physical-driver acceptance.
- The existing processor chips continue to use `ModelPaths` model-presence checks and native runtime checks; no speculative filename-based processor gate was added. Full processor/backend availability validation remains open.
- Physical-device inference, background/recovery acceptance, launcher refresh/upgrade behavior, memory/thermal measurements, the full QA matrix, QNN/HTP validation and a signed release build remain unverified. Do not infer release readiness from CI. See [Part 3 handoff](docs/AGENT_3_HANDOFF_REPORT.md), [testing strategy](docs/TESTING_STRATEGY.md), and [implementation plan](docs/IMPLEMENTATION_PLAN.md).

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
