# Changelog

## 2026-11-29

- Added adaptive ncnn CPU inference threading: up to two workers in low-memory mode and up to four otherwise.
- Explicit CPU selection now skips Vulkan device enumeration; automatic mode still discovers an available GPU and falls back to CPU when none is present.
- Expanded automatic low-memory activation to Android low-RAM devices and devices reporting under 6 GiB total RAM; updated Settings descriptions in English, Russian, and Chinese.
- Added three CPU fallback regression checks. Python regression suite passes 7/7 and Kotlin Debug compilation passes.
- CPU APK verification remains blocked: this checkout has no staged ncnn Android archives, and QNN SDK/CMake prerequisites are still absent. No native build or CPU-only device test has passed.

- Imported the 109-file Android application project from upstream commit
  `afe1467e4c50c05c401283caedd3795d9d2d88d1` under `work/android/`.
- Compared the Dropbox `/faceswap` snapshot with upstream and documented file/version
  differences in `SOURCE_INVENTORY.md`.
- Removed mandatory NSFW classifier loading and inference from the native processing
  pipeline.
- Removed NSFW model requirements from model-path resolution, model downloads, app
  preflight, and Settings inventory.
- Removed dormant NSFW aliases and stale classifier-specific placement/probe comments
  from the native NCNN/QNN interface and initialization code.
- Retained no-op Kotlin/JNI compatibility interfaces.
- Added build, source, licensing, and implementation documentation.
- Hardened model downloads with bounded manifest HTTP timeouts, preserved early Cancel
  actions, and atomic replacement after checksum verification.
- Recorded the exact local build-environment failure: JDK 17, Android SDK/NDK, QNN SDK,
  and the uncached Gradle 8.13 distribution are unavailable; wrapper bootstrap fails on DNS.
- Added a single-flight service-start guard so rapid repeated taps cannot launch
  concurrent workers that corrupt the same resumable model file.
- Removed obsolete `ContentGate` calls from source/target registration, preview, player,
  video, portrait, batch, self-test, and the HTTP API; removed the preview engine's gate
  callback while retaining no-op Kotlin/JNI compatibility interfaces.
- Added four Python regression checks for the no-classifier call-site contract and inert
  compatibility shim.
- Verified Gradle configuration, Kotlin Debug/Release compilation, and the Gradle test
  lifecycle on a remote JDK 17 / Android SDK 35 host. The test source sets are `NO-SOURCE`.
- Full APK/native build remains blocked at `:app:qnnStage` by the missing Qualcomm
  QAIRT/QNN SDK (`QnnBackend.h`); Android CMake 3.22.1 is also absent. No device test passed.
- Android lint reports 29 existing project errors and 72 warnings, in unchanged UI and
  translation resources; none of the changed Kotlin files has a lint error.
