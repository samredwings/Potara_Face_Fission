# Changelog

## 2026-11-29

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
- Build and device regression verification remain pending.
