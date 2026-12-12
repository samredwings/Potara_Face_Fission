# Android build

The application source is under `work/android`. Use JDK 17, Android SDK platform 35,
Android build tools 34.0.0, NDK 27.2.12479018 and CMake 3.22.1. Set `sdk.dir` in the
ignored `local.properties` file or set `ANDROID_HOME`.

The native build requires Qualcomm QAIRT/QNN headers and runtime libraries. These
proprietary SDK inputs are intentionally not committed. Set `QNN_SDK_ROOT` or
`QAIRT_SDK_ROOT` to the installed SDK and let `stage_qnn.sh` stage the required files.
The optional ncnn backend is built/staged separately through `stage_ncnn.sh`.

From the repository root:

```sh
cd work/android
./gradlew tasks
./gradlew :app:assembleDebug
./gradlew :app:test
```

Gradle checks QNN staging during `preBuild`. If staging fails, inspect the exact error
from `stage_qnn.sh` and the installed QAIRT SDK version. Do not add proprietary QNN
headers or runtime libraries to Git.

For Kotlin/UI-only work, a matching prebuilt native library set may be supplied:

```sh
./gradlew :app:assembleDebug -PprebuiltNativeDir=/absolute/path/to/native-libraries
```

That directory must contain `arm64-v8a/libffnative.so`, `libc++_shared.so`, and the
matching `libQnn*.so` runtime libraries. **Do not use an upstream prebuilt
`libffnative.so` for this fork's native changes.** Rebuild native code whenever
`ffpipe.cpp`, `ffpipe.h`, `ffjni.cpp`, or other native sources change. The prebuilt
option is only suitable when the native sources and Kotlin/JNI interface are unchanged.

The debug APK is generated under `app/build/outputs/apk/debug/`. Keep signing keys and
`keystore.properties` local and out of Git.

## CPU-only build

A CPU-only APK does not require the Qualcomm QAIRT SDK. Build and stage the Android arm64
ncnn static archive with `NCNN_VULKAN=OFF` and `NCNN_OPENMP=ON` using
[CPU-only build instructions](../../docs/BUILD_INSTRUCTIONS.md), then run:

```sh
./gradlew :app:assembleDebug -PcpuOnly=true
```

This mode excludes the QNN implementation, keeps its JNI compatibility probes as explicit
stubs, and omits QNN runtime libraries. It uses the ncnn core model set (yoloface, fan2d,
arcface, hyperswap 1a; optional gpen). LivePortrait and edtalk are not part of the current
ncnn model set. Device-level tests are still required before calling the CPU-only workflow
complete. For a host-side model graph smoke test, set `MODEL_DIR` to the downloaded ncnn
model folder and run `bash tests/run_ncnn_cpu_smoke.sh` with `NCNN_ROOT` pointing to the ncnn
source checkout. This checks graph loading and finite CPU outputs, but does not replace
Android ARM64 device testing.

## NCNN Vulkan build (non-Qualcomm GPUs)

For ARM64 devices without Qualcomm Hexagon HTP, the app can be built with the NCNN
Vulkan backend and without proprietary QNN libraries. This is a separate profile from
the CPU-only build above. Use Android API 24 or newer, and build ncnn with Vulkan and
OpenMP enabled. The pinned NCNN revision uses its glslang submodule and the in-house
SIMPLEVK loader on Android.

The repository workflow `.github/workflows/ncnn-vulkan-apk.yml` performs the reproducible
build from pinned NCNN source and creates an ARM64 debug APK:

```sh
cd work/android
./gradlew :app:assembleDebug -PncnnOnly=true --no-daemon
```

The staged `work/android/ncnn/STAGED.txt` must report `NCNN_VULKAN:BOOL=ON` and
`NCNN_OPENMP:BOOL=ON`. The `ncnnOnly` profile skips QNN staging, excludes QNN runtime
libraries and requires the real NCNN static archive. The existing `cpuOnly` profile still
requires `NCNN_VULKAN=OFF`; the two profile flags cannot be combined.

When Vulkan is compiled, the native backend compares detector output from the device GPU
against the device CPU before trusting GPU inference. A failed comparison pins inference
to the CPU. This guard is a runtime safety fallback, not proof that a particular phone's
Vulkan driver passes. Validate the GPU path and output quality on the target handset before
relying on acceleration.
