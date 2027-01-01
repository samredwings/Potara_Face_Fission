# Source inventory and Dropbox comparison

## Imported Android project

The destination repository previously contained documentation only. The Android
application source has now been imported under `work/android/` from the pinned upstream
commit `afe1467e4c50c05c401283caedd3795d9d2d88d1`.

| Area | Files |
|---|---:|
| Android/Gradle build configuration and scripts | 13 |
| App assets | 3 |
| Native C++ source, headers and CMake (current) | 20 |
| Kotlin application and UI source (current) | 38 |
| Android resources (current) | 40 |
| App assets (current) | 3 |
| Tracked files under `work/android/` (current) | 142 |

The import includes the Gradle wrapper, app manifest, Kotlin application, UI, JNI bridge,
C++ pipeline, native build configuration, Android resources, and build/staging scripts.
Model weights and proprietary QNN SDK headers/runtime libraries are not included.

## Dropbox `/faceswap` snapshot

The Dropbox folder contains a partial source snapshot, not a complete Android project.
The earlier documented snapshot contained 17 files; a later live listing surfaced 15 items.
Treat either count as historical inventory, not a substitute for the GitHub source tree.
The snapshot contains Kotlin/C++ source and translated strings only; it has no staged ncnn archive, converted ncnn model pairs, model weights, or Qualcomm SDK payloads. The CPU build therefore uses the public `ncnn_preview` model manifest and a locally built ncnn library rather than expecting those binary dependencies in Dropbox.
The 17-file historical list included `MainActivity.kt`, `ffjni.cpp`, `ffpipe.cpp`,
`ffpipe.h`, `ApiServer.kt`, `NativePipe.kt`, `PreviewEngine.kt`, `LiveEngine.kt`,
`ModelPaths.kt`, two `ModelDownload` variants, two `ContentGate` variants, and
several translated `strings.xml` files.

Comparison findings:

- The Dropbox copies of `MainActivity.kt`, `ffjni.cpp`, `ffpipe.cpp`, `ffpipe.h`,
  `ApiServer.kt`, `NativePipe.kt`, `PreviewEngine.kt`, `LiveEngine.kt`, and
  `ModelPaths.kt` match the pinned upstream source after trimming the extra trailing
  newline added by Dropbox text extraction.
- Dropbox `ModelDownload.kt` is a separate, older 5 KB CDN-based downloader and does
  not match the current tier/manifest downloader API used by the imported application.
- Dropbox `ModelDownload_1.kt` is an older 16 KB tier downloader. The imported upstream
  `ModelDownload.kt` is the current 20 KB implementation with resumable transfers and
  checksum verification; it was retained as the base and updated for this fork.
- Dropbox `ContentGate.kt` and `ContentGate_1.kt` are historical partial-snapshot
  artifacts. Neither file is present in the current application source tree, and neither
  is an active content-classification dependency.
- `ContentGate_1.kt` was a duplicate object definition and was not imported as an
  application source file.
- The full upstream Android project was used for missing build files, resources, and
  Kotlin/native components. The Dropbox snapshot was not allowed to overwrite the
  complete project wholesale.

## Modified source files

The first implementation pass modifies:

- `work/android/app/src/main/cpp/ffjni_guard.h`
- `work/android/app/src/main/cpp/ffjni_buffer.h`
- `work/android/tests/ffjni_guard_test.cpp`
- `work/android/tests/test_jni_exception_guard.py`

- `work/android/app/src/main/cpp/ffpipe.cpp`
- `work/android/app/src/main/cpp/ffpipe.h`
- `work/android/app/src/main/cpp/ffnn.h`
- `work/android/app/src/main/cpp/ffnn_ncnn.cpp`
- `work/android/app/src/main/cpp/ffnn_qnn.cpp`
- `work/android/app/src/main/cpp/ffjni.cpp`
- `work/android/app/src/main/java/com/facefusion/mobile/ContentGate.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/MainActivity.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/ModelPaths.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/ModelDownload.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/NativePipe.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/LiveEngine.kt`
- `work/android/app/src/main/java/com/facefusion/mobile/ui/SettingsScreen.kt`
- `work/android/app/build.gradle.kts`
- `work/android/BUILDING.md`

See [CONTENT_GATE_REMOVAL.md](CONTENT_GATE_REMOVAL.md) for the behavior-level change.

## CPU optimization additions (2026-12-09)

- \`work/android/tools/optimize_ncnn_fp16.py\` — manifest-verified, fail-closed NCNN FP16 export utility.
- \`work/android/tests/test_ncnn_fp16_optimizer.py\` — exporter validation and failure-path regressions.
- \`work/android/tests/test_track_embedding_cache.py\` — guarded ArcFace reuse, cache lifecycle and selection-compatibility regressions.
- \`work/android/tests/ncnn_cpu_smoke.cpp\` — host smoke inputs allocated through NCNN's aligned Mat allocator.
- \`work/android/tests/test_cpu_only_build.py\` — host smoke alignment source contract.
- \`work/android/app/src/main/cpp/ffpipe.cpp\` — reuse the cached 512-D identity on confident single-face tracked frames only when the default swapper weight makes target-identity blending zero and no embedding-based selector is active.

The path-based NCNN model loader remains in production. The mmap prototype was removed after the same-model host comparison measured 27.1% higher peak RSS than the original loader.

## Current regression suites (2026-12-08)

- Python source/behavior regression modules: 15 files, **111 tests**.
- Kotlin/Robolectric behavior tests: 11 test classes, **54 tests**.
- These test counts are separate from the original 109-file import snapshot; subsequent
  native, UI, resource, build, and test additions account for the current 148 tracked
  Android-project files.
