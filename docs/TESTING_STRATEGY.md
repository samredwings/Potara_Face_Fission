# Testing strategy

**Current status snapshot:** 2027-01-01; source snapshot `98fdfaaff80c72129e4f00fd0db7cd094028987f`; app `0.10.2` / versionCode `141`. The audit's older run records below are historical. Physical handset, quality and release gates remain open.

The current app namespace/identity is `com.potara.facefission`. Historical run records below retain their original package IDs and must not be used as evidence for the renamed build.

Local source validation: **245 Python regressions** and the SemVer/versionCode gate pass. The local environment could not complete an Android Gradle build because Android SDK components were unavailable; the exact-commit GitHub Actions workflows provide the Android validation below.

## Current-head CI verification — 2027-01-01

The exact `98fdfaaff80c72129e4f00fd0db7cd094028987f` commit passed all three workflows:

- Android CPU/JVM checks, run [`53171248029`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/53171248029): Python/source checks, native stub build, Gradle tests and lint passed.
- NCNN CPU ARM64 debug APK, run [`53171260811`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/53171260811), artifact ID `18414850895`: `potara-face-fission-0.10.2-cpu-dev-debug.apk`, SHA-256 `dfab3bdf4ce321f417702bd1c355ebda7ec7835b5b3793d97b1331a54e651eed`.
- NCNN Vulkan ARM64 debug APK, run [`53171267521`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/53171267521), artifact ID `18414910539`: `potara-face-fission-0.10.2-vulkan-dev-debug.apk`, SHA-256 `db6d64503427155e8a8daf8868e0b2bb2e8173a75d8a547f98571d4d89b2776e`.

Both APKs have valid ZIP structure and the ARM64 native library; build metadata confirms the expected package/version and backend flags. This does not establish target-device inference, image/video quality, or signed-release readiness.

## 2027-01-01 verification snapshot

| Check | Exact result |
|---|---|
| Audit baseline | `08d667c7e2c54d55fc5fd1e480e1c6bf117f1634`; app `0.9.60` / versionCode `138` |
| January 1 CPU/JVM CI | 233 Python regressions and Kotlin/Robolectric/lint/Release Kotlin checks passed in run `53080562318` |
| January 1 CPU APK CI | Run `53080562343` passed; `com.facefusion.mobile.dev.debug`, `0.9.60-dev-mic-debug`, versionCode `138`, SHA-256 `251c4d3fafb0a919c900ead8abb5ee2e16dff4a484b6399b4b01701b9cb34ba6`, artifact ID `18378495719` |
| January 1 Vulkan CI | Run `53080562317` completed native build, Gradle tests/lint/APK assembly, but the former stable-certificate gate rejected the isolated debug signer and skipped upload |
| January 1 Vulkan policy | Changed to parallel-install `com.potara.facefission.dev.debug` identity; this change is source-tested but is not itself a successful CI artifact |
| Current local source suite | 244 Python regressions pass after the package migration and build identity patch |
| Physical acceptance | Open: RMX5303 still/video, quality, Live, batch, memory/thermal, model recovery and signed release |

## Automated layers

| Layer | Current result | Coverage |
|---|---:|---|
| Python regression suite | **216/216 (CI, 2026-12-26)** | Passed on follow-up `main` CPU/JVM run `51979741713`; source contracts, API framing/security, manifest integrity, hosted BFS, JNI/media lifecycle, model manifest/backend binding, consent and CPU-build checks |
| Kotlin/Robolectric | **Passed in CI (2026-12-26)** | `:app:testDebugUnitTest` completed successfully on exact encoder-fix commit `f5a5331` and follow-up `main`; workflow summary does not publish an executed-test count |
| Android lint | **Passed in CI (2026-12-26)** | `:app:lintDebug` completed successfully on the encoder-fix commit and follow-up `main`; no lint errors blocked the build |
| Debug/Release Kotlin compile | **Passed** | `:app:compileDebugKotlin :app:compileReleaseKotlin -x qnnStage` |
| Release R8/resource shrinking | **Passed** | `:app:minifyReleaseWithR8 :app:shrinkReleaseRes -x qnnStage`; this is not a complete backend-enabled APK assembly |
| Android ARM64 native CMake compile | **Passed** | NDK 27.2.12479018, `FF_COMPILE_ONLY=ON`, explicit QNN/NCNN stubs; JNI and full shared pipeline sources compile/link |
| Host native buffer regression | **Passed** | `ffjni_buffer_test.cpp`: I420 parity/size, YUV plane stride/capacity, and 64M-pixel boundary |
| Hosted GitHub Actions | **All 3 workflows passed (2026-12-26)** | Android CPU/JVM, NCNN CPU ARM64 APK and NCNN Vulkan ARM64 APK on encoder-fix commit `f5a5331`; follow-up docs-only `main` also passed CPU/JVM CI. See verification record below |


## Latest CI verification — encoder lifecycle fix (2026-12-26)

Code commit: `f5a53312883a51720975da9a3a918905e63fd7c7` (`fix(video): close encoder input images promptly`), Potara 0.9.57 / versionCode 135. The exact code commit passed all three required workflows:

- Android CPU/JVM workflow run [`51979717867`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979717867): Python regressions, ARM64 native-stub compilation, `:app:testDebugUnitTest`, `:app:lintDebug` and `:app:compileReleaseKotlin` all passed.
- NCNN CPU ARM64 APK workflow run [`51979717900`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979717900): pinned NCNN CPU/OpenMP build, Python regressions, Gradle tests/lint/APK assembly, native backend/package verification and artifact upload all passed. APK SHA-256: `ba5bccc7e65ec006e8a2b8cdb1043b62819be6deba2c56d05b6e6b285150e4a9`; artifact ID `17924905871`.
- NCNN Vulkan ARM64 APK workflow run [`51979717857`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979717857): pinned NCNN Vulkan/SimpleVK/OpenMP build, Python regressions, Gradle tests/lint/APK assembly, Vulkan backend/package verification and artifact upload all passed. APK SHA-256: `dd86f92bc94fc0ca66550acd1a38934f6ddf880bb24d2fb02c1c59a72a04b0e7`; artifact ID `17924727900`.

Both APKs are debug install-test builds named `potara-face-fission-0.9.57-debug.apk`, package `com.facefusion.mobile.debug`, versionCode 135, ABI `arm64-v8a`, NCNN revision `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`, OpenMP ON and QNN OFF. CPU build has Vulkan OFF; Vulkan build has Vulkan/SimpleVK ON. GitHub Actions artifacts have 14-day retention and are not signed release APKs.

The follow-up documentation-only commit at the time of that additional check was `7c37dbdb2e3b0e25babf7ee06959cc1afe914b3a`. It passed [Android CPU/JVM run `51979741713`](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979741713): 216/216 Python regressions, ARM64 native-stub compile, Kotlin/Robolectric, lint and Release Kotlin compilation. The later `main` commits update only `docs/IMPLEMENTATION_PLAN.md` and `docs/TESTING_STRATEGY.md`; they do not change the verified application source.

The new encoder input-Image close-before-queue regression is included in the Kotlin test source and passed with the exact `f5a5331` workflow. These results establish host CI/build/package correctness only. They do **not** establish that the Image-lifecycle change resolves the RMX5303 60-second finalization failure, nor do they establish real-device inference, codec cancellation, memory, thermal, Live or batch behavior.

## RMX5303 test install and hardware acceptance

The **Build NCNN CPU Debug APK** workflow defaults pushes to `main` to the isolated developer identity: it sets `-PdevBuild=true`, verifies application ID `com.potara.facefission.dev.debug`, and uploads `potara-face-fission-ncnn-cpu-arm64-parallel-device-debug`. Manual dispatch also defaults `parallel_install=true`; explicitly setting it false builds `com.potara.facefission.debug`. See [DEVICE_ACCEPTANCE.md](DEVICE_ACCEPTANCE.md) for installation and handset procedure.

This developer-debug package is distinct from the legacy `com.facefusion.mobile.debug` install. Keep the legacy app installed; export/import model files using the app's supported model backup flow and verify the imported inventory. The new package's preferences and job history do not migrate. The build is ARM64 NCNN CPU (Vulkan OFF, OpenMP ON, QNN OFF), intended as the first RMX5303 encoder/reliability pass.

Follow [DEVICE_ACCEPTANCE.md](DEVICE_ACCEPTANCE.md) for the full procedure, test order and acceptance criteria. M1–M3 remain **open** until still assignment, the formerly failing long-video finalization, Pause/Resume, hard Cancel, partial-output cleanup and the next-job recovery are verified on the physical RMX5303. Host CI does not close this gate.

## Earlier CI verification — 0.9.57 base commit (2026-12-26)

The earlier install-test base `bcb66d2c59320613e43bd1a473dde891cd9f0dcc` also passed Android CPU/JVM run `51954633224`, NCNN CPU run `51954633221`, and NCNN Vulkan run `51954633347`. Its APK hashes are retained in Git history and the execution plan; those APKs predate the encoder input-Image lifecycle fix and should not be used for validating that change.

## Verified emulator smoke

- Android 15 app launch remained stable for 25 seconds after final rebuild.
- Loopback API through adb forward: GET / returned HTTP 200; chunked transfer framing returned HTTP 400. LAN binding stayed off.
- Still inference: 640x800 output reopened and identity embedding check passed.
- Four-frame H.264 inference: output finalized and all four frames decoded.
- Hosted BFS: current public Hub revision and /config were fetched without transmitting photos; the app pins the commit and has static regression coverage for fail-closed order.

## Release/device matrix still open

| Case | Status |
|---|---|
| realme C71 still swap | Not run; device not attached |
| realme C71 video swap | Not run |
| low-memory enabled/disabled A/B | Not run on handset |
| sustained thermal/battery | Not measured |
| live camera permission/recovery | Not fully QA'd on physical device |
| batch queue, cancel and resume on handset | Not fully QA'd |
| corrupt/missing model recovery on physical device | Not run |
| QNN runtime and signed release | Blocked: proprietary SDK and signing key unavailable |
| BFS revision drift rejection through Android runtime | Static regression and code review; no photo upload performed |

Do not mark a row complete from a successful emulator build alone. Attach device, OS, fixture hashes, elapsed time, memory and output verification when closing a row.
