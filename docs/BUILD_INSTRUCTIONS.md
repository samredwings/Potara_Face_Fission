# Android build instructions

The complete application source is in [`../work/android/`](../work/android/). The
source-specific build notes are in [`work/android/BUILDING.md`](../work/android/BUILDING.md).

## Required toolchain

- JDK 17
- Android SDK platform 35
- Android build tools 34.0.0
- Android NDK 27.2.12479018
- CMake 3.22.1
- Qualcomm QAIRT/QNN SDK headers and Android/Hexagon runtime libraries
- Staged ncnn Android libraries (`work/android/ncnn/lib/libncnn.a`) for CPU-only/non-Qualcomm devices

Set `ANDROID_HOME` or create the ignored `work/android/local.properties` with the
local SDK path. Set `QNN_SDK_ROOT` or `QAIRT_SDK_ROOT` to the installed Qualcomm SDK.

## Commands

From the repository root:

```sh
cd work/android
python3 -m unittest discover -s tests -p 'test_*.py' -v
./gradlew tasks
./gradlew :app:assembleDebug
./gradlew :app:test
```

Gradle checks/stages QNN dependencies during `preBuild`. The QNN headers and runtime
libraries are proprietary SDK inputs and must remain outside Git. Use
`stage_qnn.sh` and `stage_ncnn.sh` according to the installed SDK/backend.

**CPU-only devices require the ncnn backend to be linked into the APK.** The source seam
`ffnn_ncnn.cpp` is not enough by itself: Gradle enables it only when the staged
`work/android/ncnn/lib/libncnn.a` and its companion archives/headers exist. Without that
staged build, this checkout produces a QNN-only native library and a phone without an NPU
has no inference backend. Stage the Android arm64 ncnn build before treating a CPU-only APK
as ready. The ncnn CPU path uses a bounded worker count (up to two in low-memory mode),
turns off Winograd in that mode, and skips Vulkan initialization when CPU is explicitly
pinned. Automatic low-memory mode now covers Android low-RAM devices and devices reporting
under 6 GiB total RAM.

A prebuilt native library directory is suitable only for Kotlin/UI-only work where the
native source and JNI interface are unchanged. This fork modifies the native pipeline;
rebuild `libffnative.so` from the current source before runtime validation.

## Original local environment check (2026-11-29)

The available development container does not currently have the required Android build
toolchain:

- OpenJDK 21.0.12 is installed; the project requires JDK 17.
- `ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset. No Android SDK platform, `android.jar`,
  `sdkmanager`, or `adb` was found in the inspected system paths.
- Android NDK 27.2.12479018 and the Qualcomm QAIRT/QNN SDK were not found.
- Host CMake 3.31.6 and Ninja are present, but the project requires the Android SDK's
  CMake 3.22.1 installation.

The Gradle wrapper was invoked from `work/android`:

```sh
./gradlew :app:tasks --offline
```

It attempted to bootstrap Gradle 8.13 and stopped before Gradle project configuration with:

```
java.net.UnknownHostException: services.gradle.org
```

The wrapper distribution is not cached and outbound DNS/network access is unavailable.
This is an environment bootstrap failure, **not** a Kotlin, C++, or application build
failure. No APK build or Android device test has passed.

## Remote Android build-host verification (2026-11-29)

A remote Linux x86_64 build host was provisioned to continue the build without changing the
repository's single-`main` workflow. Its verified toolchain is:

- OpenJDK 17.0.21.1.
- Android SDK at `/opt/android-sdk`, with platforms 35 and 36.
- Android build tools 34.0.0, 35.0.0, and 36.0.0.
- Android NDK 27.2.12479018 (installed by Gradle during configuration).
- Gradle wrapper 8.13 (downloaded and used successfully).
- Android SDK CMake 3.22.1 is not installed.
- Qualcomm QAIRT/QNN SDK is not installed; `QNN_SDK_ROOT` is unset and no
  `QnnBackend.h` is present at the staging script's configured default path.

Commands and results, from `work/android`:

```sh
./gradlew :app:tasks --no-daemon
# BUILD SUCCESSFUL

./gradlew :app:compileDebugKotlin -x qnnStage --no-daemon
# BUILD SUCCESSFUL (after the classifier call-site cleanup)

./gradlew :app:test -x qnnStage --no-daemon
# BUILD SUCCESSFUL; Debug and Release Kotlin/Java compile tasks pass,
# but Gradle reports NO-SOURCE for the unit-test source sets.

./gradlew :app:lintDebug -x qnnStage --no-daemon
# BUILD FAILED: 29 errors, 72 warnings. The errors are in unchanged LiveScreen.kt
# (UnusedBoxWithConstraintsScope) and strings.xml (missing ru/zh translations).
# No lint errors are reported in changed Kotlin files; MainActivity has one
# existing SdCardPath warning.

./gradlew :app:assembleDebug --no-daemon
# BUILD FAILED at :app:qnnStage:
# No QNN headers under /workspace/toolchains/qairt/current/include/QNN
# Set QNN_SDK_ROOT to an extracted QAIRT SDK root.
```

The project-level Python source regression suite also passes all four checks. The full APK
build did not reach CMake, C++ compilation, or JNI linking because QNN staging fails first.
No APK installation, emulator session, or on-device image/video/live test has passed.

## Current result

The content-classifier call-site cleanup and adaptive CPU low-memory profile are applied.
Python source regression checks and Kotlin Debug compilation are verified. The current
checkout has no staged ncnn archives, so its native build does not include the CPU backend;
full native/APK assembly also still requires the matching QAIRT/QNN SDK and Android CMake
3.22.1. Device workflow and CPU performance/memory measurements remain open. The local
container described above is still missing its build toolchain, but the remote host now
provides a working Gradle/JDK/Android SDK environment for the remaining native work.
