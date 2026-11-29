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

## Current result

No Gradle build or Android device test has been executed in the current development
session. Do not treat source import or static inspection as a successful build.
