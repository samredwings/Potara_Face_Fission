# Android build instructions

APK releases and install-test builds follow [the Potara versioning policy](VERSIONING.md):
small fixes bump PATCH, medium fixes bump MINOR (resetting PATCH), and major changes
bump MAJOR (resetting MINOR and PATCH). Every new APK identity also increments Android
`versionCode` by exactly one. The NCNN CPU APK workflow enforces this rule against the
previous commit and records the actual manifest version in `build-info.txt`.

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
under 8 GiB total RAM, including nominal 8 GB devices that Android reports at roughly 7.5 GiB.
Large NCNN CPU video inputs default to a 1080p short-edge cap before inference; QNN/NPU
video keeps source resolution unless the user selects a lower output size.

A prebuilt native library directory is suitable only for Kotlin/UI-only work where the
native source and JNI interface are unchanged. This fork modifies the native pipeline;
rebuild `libffnative.so` from the current source before runtime validation.

## CPU-only Android build (no Qualcomm SDK, no Vulkan)

The repository now has a separate CPU-only build mode. It compiles the native face pipeline
with ncnn, excludes the proprietary QNN runner, skips QNN staging, and removes any QNN runtime
libraries from the APK. The staged ncnn archive must be built for Android `arm64-v8a` with
`NCNN_VULKAN=OFF` and `NCNN_OPENMP=ON`.

```sh
export ANDROID_NDK="$ANDROID_HOME/ndk/27.2.12479018"
export NCNN_ROOT="$HOME/ncnn"

git clone https://github.com/Tencent/ncnn.git "$NCNN_ROOT"
git -C "$NCNN_ROOT" checkout e8a008917ed6e477b14abf48ccb3a95fe6a778f6
cmake -S "$NCNN_ROOT" -B "$NCNN_ROOT/build-android-cpu" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-23 \
  -DNCNN_VULKAN=OFF -DNCNN_OPENMP=ON -DNCNN_SHARED_LIB=OFF \
  -DNCNN_BUILD_TOOLS=OFF -DNCNN_BUILD_EXAMPLES=OFF -DNCNN_BUILD_TESTS=OFF
cmake --build "$NCNN_ROOT/build-android-cpu" --parallel
NCNN_ROOT="$NCNN_ROOT" NCNN_BUILD="$NCNN_ROOT/build-android-cpu" \
  bash work/android/stage_ncnn.sh

cd work/android
./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon
```

`stage_ncnn.sh` copies the static archive and both ncnn header roots to the ignored
`work/android/ncnn/` staging directory. Gradle checks the staged metadata before accepting
`-PcpuOnly=true`; it rejects Vulkan-enabled or non-OpenMP archives. The generated CPU debug
APK is named `potara-face-fission-<version>-debug.apk` under
`app/build/outputs/apk/debug/`.

The CPU-only build keeps the same JNI and face-processing pipeline. QNN probe functions
remain ABI-compatible but report that QNN is disabled; automatic backend selection then
chooses ncnn. `NativePipe.hasNcnnVulkanBackend()` lets the UI hide GPU-only controls when
Vulkan was not compiled. The CPU-only `libffnative.so` should depend only on Android system
libraries and `libc++_shared.so`, not QNN or Vulkan runtime libraries.

The published `ncnn_preview` model set currently supplies the required core graphs:
`yoloface`, `fan2d`, `arcface`, and `hyperswap` 1a. `gpen` is an optional CPU enhancer.
The app downloads these model files on demand; weights are not embedded in the APK. The
current ncnn graph map does not include `edtalk`, LivePortrait (`lp_feature`, `lp_motion`,
`lp_gencut`, `lp_mlp`), or `fan685`; those optional processors are therefore not available
in this CPU-only model set. Do not report them as CPU-supported until converted model pairs
are published and tested. The core still-image, video, camera/live-swap, and batch entry
points use the shared native face pipeline, but target-phone end-to-end behavior still needs
device verification.

To execute the published model graphs on a host CPU before installing the APK, download the
required ncnn model pairs into a flat directory and run:

```sh
MODEL_DIR=/path/to/ncnn-models NCNN_ROOT="$HOME/ncnn" \
  bash work/android/tests/run_ncnn_cpu_smoke.sh
```

The runner builds a host ncnn CPU library, forces the ffnn seam onto CPU, and checks that the
required detector, landmark, recognizer, and hyperswap graphs execute with finite outputs;
it also tests the optional `gpen` enhancer when its pair is present. This is a
host graph smoke test, not a substitute for ARM64 Android or target-device testing.

## CPU-only build verification (2026-11-30)

- Built ncnn from upstream source commit `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`
  for Android `arm64-v8a`, static, OpenMP on, Vulkan off.
- Staged `libncnn.a` (76,275,606 bytes) and headers locally; staging is derived and ignored
  by Git, so a clean checkout must repeat the build/stage steps above.
- `./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace` completed with
  `BUILD SUCCESSFUL`; `:app:qnnStage` was `SKIPPED` as intended.
- APK inspection found an AArch64 `libffnative.so` and no QNN or Vulkan runtime libraries.
- A separate host x86 CPU smoke test loaded and executed `yoloface`, `fan2d`, `arcface`,
  `hyperswap` 1a, and optional `gpen`; all returned finite output tensors with 168,000,
  278,528, 512, 196,608, and 196,608 floats respectively. This verifies graph loading and
  ffnn input mapping on a host CPU, not on Android ARM64.
- Installed and launched the debug APK on the Android emulator (API 35). The emulator
  advertises `x86_64,arm64-v8a`; Android loaded the APK's arm64 `libffnative.so` through its
  arm64 translation layer and MainActivity appeared without an app fatal exception or
  `UnsatisfiedLinkError`. This is not native arm64 handset execution.
- Pushed the published ncnn model files to the app's model directory. The device-side
  self-test confirmed the files were readable and reported `backend: ncnn` plus
  `vulkan: NO, everything on the CPU`. A retry with only the four required core model pairs
  (optional GPEN removed) was killed during native model initialization by the emulator
  low-memory killer at about 754 MB RSS / 1.25 GB PSS. The emulator reports 2,531,956 kB RAM;
  system swap was low and the minimum memory watermark was breached. This is an emulator
  memory-limit failure, not a completed inference test.
- The realme C71 handset was not attached. Android end-to-end model loading/inference and
  image/video/live/batch workflows, target-device peak RAM, and sustained thermal behavior
  remain unverified; the 6 GB target device is still required for that verification.

## Fresh verification (2026-12-01)

On a clean Linux Android build host with JDK 17 and Android SDK/NDK 27.2.12479018:

- `python3 -m unittest discover -s tests -p 'test_*.py' -v`: **34/34 passed**. This includes five new BFS service-contract preflight source-regression checks.
- `./gradlew :app:test -x qnnStage --no-daemon`: **BUILD SUCCESSFUL**; Gradle reports `NO-SOURCE` for Android unit-test source sets, so this task is not evidence of Android/JUnit tests running.
- `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin -x qnnStage --no-daemon`: **BUILD SUCCESSFUL**.
- `./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace`: **BUILD SUCCESSFUL** (39 actionable tasks; QNN staging skipped as intended). Staged ncnn was the previously built Android arm64 static/OpenMP, Vulkan-off archive from pinned upstream commit `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`.
- Fresh APK: `app/build/outputs/apk/debug/facefusion-mobile-0.9.41-debug.apk`, 41 MB; SHA-256 `d32c8cf9caa614ca480ac0600c79d8ba8c3f45843b151c281e58136ce0549a40`. The APK/build artifacts and staged ncnn archive are local/ignored and are not committed.
- Installed the fresh APK on a newly attached Android 15 Pixel 9 emulator and launched `com.facefusion.mobile.debug`. The app process remained alive; Android loaded `arm64/libffnative.so` successfully. The inspected log window contained no `FATAL EXCEPTION` or `UnsatisfiedLinkError`.
- Checked the live public Space `/config` before any image upload: HTTP 200, 33,415-byte response, `space_id=hugging-apps/bfs-best-face-swap`, Gradio 6.28.0, `/gradio_api`, nine ordered `face_swap` inputs with the exact expected types/labels, and two outputs (`imageslider`, `number`). The model and resolution values used by the Android payload are present. No user photos were uploaded in this contract check.
- The app now fetches and validates that bounded `/config` before creating temporary upload copies or transmitting either photo. A changed Space identity, API prefix, input/output schema, or submitted model/resolution choice causes a fail-closed compatibility error stating that no photos were uploaded.
- These checks verify Python source guards, Kotlin compilation, APK assembly, emulator installation/launch, native library loading and live API metadata compatibility. They do **not** verify a new BFS inference request, native model initialization/inference on Android, video/live/batch processing, or the target realme C71 handset. The Pixel 9 launch check is not a substitute for real-device CPU/RAM/thermal acceptance.

## Fresh verification (2026-12-02)

After hardening the resumable model downloader, on the same Linux Android build host with JDK 17 and Android SDK/NDK 27.2.12479018:

- `python3 -m unittest discover -s tests -p 'test_*.py' -v`: **41/41 passed**. Seven additional model-manifest/download regression checks cover exact `Content-Range` offsets/totals, advertised range length, pre-write size caps, and preservation of accurate short-file diagnostics.
- `./gradlew :app:test -x qnnStage --no-daemon`: **BUILD SUCCESSFUL**. Gradle still reports `NO-SOURCE` for Android unit-test source sets; this command does not represent executed Android/JUnit tests.
- `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin -x qnnStage --no-daemon`: **BUILD SUCCESSFUL**.
- `./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace`: **BUILD SUCCESSFUL** (39 actionable tasks; QNN staging skipped). The APK remains arm64 CPU-only and packages `libffnative.so`; no QNN or Vulkan runtime was added.
- Fresh `app/build/outputs/apk/debug/facefusion-mobile-0.9.41-debug.apk`: 41 MB; SHA-256 `41113e08c377ed4ef2823c189987239ed7fff3d18b0a995e654b71813503b30c`. Build outputs and the locally staged ncnn archive remain ignored/uncommitted artifacts.
- Installed the APK on an Android 15 Pixel 9 emulator and launched `com.facefusion.mobile.debug`. The `MainActivity` remained the resumed activity and the app process stayed alive. The APK contains `arm64-v8a/libffnative.so`. The inspected log window contained no `FATAL EXCEPTION` or `UnsatisfiedLinkError`. This verifies packaging/install/launch only, not runtime model loading, face inference, or target-device behavior.
- Checked both current Hugging Face and hf-mirror model URLs using `Range: bytes=16384-`. Both redirected to the Hugging Face CDN and returned HTTP 206 with `Content-Range: bytes 16384-4097167/4097168` and `Content-Length: 4080784` for the selected 4,097,168-byte manifest file. Only response headers and 16 body bytes were read; no model was downloaded in this probe.
- The Android emulator test does **not** verify the in-app model-download flow, successful native model initialization/inference, video/live/batch processing, target-device RAM/thermal behavior, or the realme C71 handset. The app remains on the stable local Hyperswap path.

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

## Current result (2026-11-30)

- The CPU-only build path is implemented on `main`: Gradle skips QNN staging, CMake excludes
  the proprietary QNN sources and links the staged static ncnn archive, and the APK excludes
  QNN runtime libraries. The verified CMake configuration is `FF_QNN=OFF`, `FF_NCNN=ON`,
  `FF_NCNN_VULKAN=OFF` for Android `arm64-v8a`.
- `python3 -m unittest discover -s tests -p 'test_*.py' -v`: **16/16 passed**.
- A clean, forced build completed successfully:
  `./gradlew clean :app:assembleDebug -PcpuOnly=true --no-daemon --rerun-tasks`.
  All 42 Gradle tasks executed; the native CMake configure/build, Kotlin compilation, JNI
  packaging and APK assembly succeeded. `:app:qnnStage` was skipped as intended.
- The 39 MB APK contains an AArch64 `libffnative.so` and no packaged QNN/Vulkan runtime
  libraries. `readelf -d` shows only Android system libraries and `libc++_shared.so` as
  dynamic dependencies.
- The published ncnn model pairs for `yoloface`, `fan2d`, `arcface`, `hyperswap` 1a, and
  optional `gpen` were downloaded from the model repository and SHA-256 verified against
  `manifest.json`. The host x86 CPU smoke harness executed all five graphs and checked finite
  output tensors (168,000; 278,528; 512; 196,608; and 196,608 floats). One initial invocation
  exited 139; it was not reproduced in nine subsequent full runs. Keep that transient in
  mind rather than treating the host smoke test as a substitute for sustained device tests.
- The current APK installed and launched on the available API 35 x86_64 emulator, whose ABI
  list includes `arm64-v8a`; Android loaded the APK's arm64 `libffnative.so` through its
  arm64 translation layer. A forced runtime self-test reported `backend: ncnn`, `vulkan: NO,
  everything on the CPU`, and `ncnn unit pin: cpu`. With no model files installed for this
  package, it then returned the expected missing-`yoloface` error. No fatal exception or
  `UnsatisfiedLinkError` occurred. This is not native arm64 handset execution.
- A separate earlier emulator self-test (the `.debug` package) had the four required model
  pairs present and reported ncnn/CPU, but the process was killed during native model
  initialization by the emulator low-memory killer at about 754 MB RSS / 1.14 GB swap; the
  emulator has about 2.5 GB RAM and its minimum memory watermark was breached. It did not
  complete inference.
- Dropbox `/faceswap` was listed and contains 17 Kotlin/C++/string-resource files only; it
  has no ncnn archive, converted model pairs, model weights, or QNN SDK payload. The CPU
  build therefore uses the published `ncnn_preview` model manifest and a locally staged
  ncnn library.
- The core still-image, video, camera/live-swap and batch entry points share the same native
  face pipeline, so they select the same CPU backend. Their Android end-to-end workflows
  have **not** been verified on a target handset. The realme C71 was not attached. Peak RAM,
  sustained thermal behavior and real-device model loading/inference remain open.
- LivePortrait, edtalk and fan685 do not have ncnn model pairs in the published set, so those
  optional processors are not available in this CPU-only model set. Do not claim full feature
  parity until their models are converted, published and tested.

## Native inference validation (2026-12-03)

The CPU-only path passed an actual still-image identity-transfer test and a short video
decode/swap/encode test on the largest Android profile available in the sandbox. This was
an Android 15 Pixel 9 Pro emulator exposing **4.01 GB** to Android, not a 6 GB profile or
the user's realme C71. Its ARM64 native library runs through the emulator's arm64
translation layer, and Vulkan is unavailable, so inference was NCNN CPU-only.

### Still-image swap test

Place ff_source.jpg and ff_target.jpg in the app's external-files directory and download
the four required model pairs through the app: yoloface_8n_b1, 2dfan4_heatmaps,
arcface_w600k_r50_b1, and hyperswap_1a_256_fp32.

Run:

    adb shell am start -n com.potara.facefission.debug/com.potara.facefission.MainActivity --es selftest 1 --es image 1 --es swap 1
    adb logcat -s ffselftest

The diagnostic calls the same NativePipe.processFrame path as preview/video, caps both
inputs at a 1024-pixel long edge, saves selftest.png, then compares source, original-target,
and output embeddings. It requires the output to be at least 0.05 cosine points closer to
the source than to the original target and reopens the saved PNG to validate dimensions.

Verified result on the 4.01 GB profile:

- One target face detected; output PNG is 640 x 800 and 388,559 bytes.
- Source/output face-embedding cosine: **0.8226**; target/output cosine: **0.0651**.
- Native still swap: approximately **77 seconds** in this CPU-only translated emulator.
- Peak app PSS was about **1.98 GB** and returned to about **118 MB** after completion.

### Video path test

Place a short H.264 clip at ff_target.mp4 beside ff_source.jpg, then run:

    adb shell am start -n com.potara.facefission.debug/com.potara.facefission.MainActivity --es selftest 1 --es swap 1
    adb logcat -s ffselftest

A 2-second, four-frame, 320 x 400, 2 fps clip completed through VideoSwapper. The output
was probed as H.264, 2.000 seconds, four frames, and fully decoded without errors. Runtime
was approximately **310 seconds** (about 77 seconds per frame) on the emulator. This proves
decode -> native swap -> encode works, but is not a representative phone speed benchmark.
Peak app PSS was about **1.98 GB** and returned to about **127 MB** after the run.

### Verification boundary

- Python source regression suite: **44/44 passed**.
- CPU-only Debug APK assembly and Release Kotlin compilation: **BUILD SUCCESSFUL**.
- Latest debug APK is about 41 MB; SHA-256:
  2bf5e8b5ea41c4da4a3e0bb163bf5bd27b55bbd0f9c603c9293fd3cf2acd2dda.
- QNN remains unavailable without the proprietary QAIRT/QNN SDK; use -PcpuOnly=true.
- The sandbox offers 2.53 GB and 4.01 GB Android profiles, not 6 GB. The 2.53 GB profile
  experienced Android low-memory reclamation during initialization; the 4.01 GB profile
  completed both inference tests without the app being killed.
- The realme C71, its actual 6 GB RAM, thermals, sustained speed and native performance
  have **not** been tested. Camera/live, batch and full user-interface acceptance remain open.


## JVM unit tests (added 2026-12-04)

The app now has a Robolectric/JUnit test source set (not `NO-SOURCE`). Run it alongside
the Python source regression suite and CPU-only build checks:

```bash
cd work/android
./gradlew :app:testDebugUnitTest -PcpuOnly=true --no-daemon
python3 -m unittest discover -s tests -p 'test_*.py'
./gradlew :app:assembleDebug :app:compileReleaseKotlin -PcpuOnly=true --no-daemon
```

Verified in this workspace: 6 JVM tests, 47 Python regressions, Debug APK assembly and
Release Kotlin compilation all pass. The latest APK SHA-256 is
`83afabe2453d7e8ba692a97878155889be96b65af4c3d740e4ff2ffe0a423fc1`. No adb target was
attached for this run; this is not device acceptance.


## API exposure decision (2026-12-04)

The local API binds to loopback by default. LAN binding remains a deliberate Settings opt-in
and uses a random per-start bearer token for protected routes. Host authorities are
allow-listed and POST Origin headers must match. The landing page and minimal liveness
response remain public. LAN mode uses cleartext HTTP rather than TLS, so the application
must be enabled only on a trusted network and stopped when finished. The token and
Host/Origin checks do not protect traffic from an on-path observer.
The streamed video request cap is 256 MiB.


## CPU-only Release packaging (2026-12-04)

`./gradlew :app:assembleRelease -PcpuOnly=true --no-daemon` completes successfully,
including CMake RelWithDebInfo, APK packaging and `lintVitalRelease`. The resulting
`facefusion-mobile-0.9.41-release-unsigned.apk` is 32 MB, package
`com.facefusion.mobile`, versionCode 115/versionName 0.9.41, and SHA-256
`6ae8572d2409e62169adf356c8ca4b6261716d5b27d22cbd6f040a1c950f3d01`.
It is **unsigned**: `apksigner verify` reports missing `META-INF/MANIFEST.MF`, expected
for the unsigned release output. No production signing key is available in this workspace.


Full `:app:lintDebug -PcpuOnly=true` now passes with **0 errors and 72 warnings**. Added Russian, Simplified Chinese and Traditional Chinese translations for the 34 previously missing string resources; no blanket lint suppression was used.


## Current verification record (2026-12-04)

- Python regression suite: **52/52**; Kotlin/Robolectric: **14/14**.
- CPU-only Debug and unsigned Release APK assembly: successful. Full lint: **0 errors / 69
  warnings** after deleting unused classifier string resources.
- Stable package default is `com.facefusion.mobile`; explicit `-PdevBuild=true` selects
  `com.facefusion.mobile.dev`. Both identities were checked with `aapt dump badging`.
- Android 15 emulator: app launch and loopback API were exercised; through `adb forward`,
  `GET /` returned HTTP 200 and chunked framing returned HTTP 400. LAN binding stayed off.
- Image and video inference figures remain the 2026-12-03 4.01 GB emulator measurements
  above. No realme C71 has been attached; physical memory, thermal and low-memory A/B are
  still outstanding.
- Final stable Debug SHA-256: `34fde14bb588d8a55983fe9874dc74b6bf9c4665da3e7bf4a552d07ca162f39e`;
  unsigned Release SHA-256: `2889f146cc26ffdde94c49730711cebd7e58e52d4d2a364ed266ba7b3cf86284`.
- Hosted BFS preflight now checks the Hugging Face Hub commit SHA `eae055aaafa6f4f0c0bea9b1e02975c3f2882092` before `/config` or image copies; changed revisions fail closed before upload.
- The GitHub Actions workflow’s first hosted run failed in setup-android@v3 because Google removed the legacy `tools` SDK package. The workflow was upgraded to setup-android@v4, which skips that deprecated package; rerun status is pending. The exact Gradle command passed locally. The final APK was reinstalled/launched after the manifest fix and remained foregrounded for 25 s; idle PSS 94,706 KiB / RSS 197,684 KiB. The AndroidManifest API comment now accurately
  states that exported=false is not socket authentication; no bearer token is implemented.

## 0.9.58 device acceptance build (2026-12-28)

The package/version details in this historical section refer to pre-migration artifacts.
Current builds use `com.potara.facefission` (debug `.debug`, developer debug `.dev.debug`)
and `PotaraTheme`; do not use the historical `adb` component names above with current APKs.

The encoder Image lifecycle test build uses **versionCode 136** and
**versionName 0.9.58-dev-mic-debug** for the isolated developer CPU APK. Its
application ID is `com.facefusion.mobile.dev.debug`, so it can be installed
alongside the existing stable app without replacing that app's package or data.
The CPU APK is built with the pinned Android ARM64 NCNN backend, OpenMP enabled,
Vulkan disabled, and QNN disabled.

Use the GitHub Actions **Build NCNN CPU Debug APK** workflow artifact for this
acceptance build; do not use an APK from an earlier 0.9.57 run. Before physical
device acceptance, confirm the installed package and version in Android App Info.

On the realme RMX5303 (Android 16), test NCNN initialization, a still-image swap,
the original long video that previously timed out during encoder finalization,
MP4 playback/probing after completion, pause/resume, cancellation, and recovery
by starting a subsequent job. Capture and share the app's bug report if any
stage fails. CI packaging does not replace this physical-device acceptance test.

## Multi-person Swap assignment acceptance (2027-01-01)

- In per-person assignment mode, every detected target face must reach the identity-based
  assignment resolver. The general **Largest face only** preference must not filter out
  assigned people; unassigned people remain unchanged.
- The same precedence applies to swap, enhancement, lip-sync, and face-edit passes.
- Changing the source chip while a person is highlighted reassigns that person's saved
  identity mapping. The compact X exits face recognition without changing the source list.
- Source regressions cover selector precedence, mode-toggle skip semantics, selected-person
  source reassignment, and the accessible X control.
- The current-main CPU debug workflow builds an isolated `.dev.debug` package so it can be
  installed alongside the existing app. It is not an update to the regular package or a
  substitute for realme RMX5303 handset acceptance.
