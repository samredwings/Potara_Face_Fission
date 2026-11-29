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
