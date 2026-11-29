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
- Optional staged ncnn libraries for the non-Qualcomm backend

Set `ANDROID_HOME` or create the ignored `work/android/local.properties` with the
local SDK path. Set `QNN_SDK_ROOT` or `QAIRT_SDK_ROOT` to the installed Qualcomm SDK.

## Commands

From the repository root:

```sh
cd work/android
./gradlew tasks
./gradlew :app:assembleDebug
./gradlew :app:test
```

Gradle checks/stages QNN dependencies during `preBuild`. The QNN headers and runtime
libraries are proprietary SDK inputs and must remain outside Git. Use
`stage_qnn.sh` and `stage_ncnn.sh` according to the installed SDK/backend.

A prebuilt native library directory is suitable only for Kotlin/UI-only work where the
native source and JNI interface are unchanged. This fork modifies the native pipeline;
rebuild `libffnative.so` from the current source before runtime validation.

## Latest environment check (2026-11-29)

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

## Current result

Source-level edits are committed, but the Android build remains blocked by the missing
toolchain and Gradle distribution. Do not treat source import or static inspection as a
successful build. Re-run the commands above after provisioning JDK 17, Android SDK 35,
NDK 27.2.12479018, CMake 3.22.1, and the matching QAIRT/QNN SDK.
