# Testing strategy

## Automated layers

| Layer | Current result | Coverage |
|---|---:|---|
| Python regression suite | **216/216 (CI, 2026-12-26)** | Source contracts, API framing/security, manifest integrity, hosted BFS, JNI/media lifecycle, model manifest/backend binding, consent and CPU-build checks |
| Kotlin/Robolectric | **Passed in CI (2026-12-26)** | `:app:testDebugUnitTest` completed successfully on the verified 0.9.57 install-test commit; the workflow summary does not publish an executed-test count |
| Android lint | **Passed in CI (2026-12-26)** | `:app:lintDebug` completed successfully; no lint errors blocked the build |
| Debug/Release Kotlin compile | **Passed** | `:app:compileDebugKotlin :app:compileReleaseKotlin -x qnnStage` |
| Release R8/resource shrinking | **Passed** | `:app:minifyReleaseWithR8 :app:shrinkReleaseRes -x qnnStage`; this is not a complete backend-enabled APK assembly |
| Android ARM64 native CMake compile | **Passed** | NDK 27.2.12479018, `FF_COMPILE_ONLY=ON`, explicit QNN/NCNN stubs; JNI and full shared pipeline sources compile/link |
| Host native buffer regression | **Passed** | `ffjni_buffer_test.cpp`: I420 parity/size, YUV plane stride/capacity, and 64M-pixel boundary |
| Hosted GitHub Actions | **All 3 workflows passed (2026-12-26)** | Android CPU/JVM, NCNN CPU ARM64 APK, and NCNN Vulkan ARM64 APK on install-test commit `bcb66d2`; see verification record below |


## Latest CI verification — 2026-12-26

Install-test commit: `bcb66d2c59320613e43bd1a473dde891cd9f0dcc` (Potara 0.9.57, versionCode 135).

- Android CPU/JVM workflow run `51954633224`: 216 Python regressions passed; ARM64 native-stub compile passed; `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:compileReleaseKotlin` completed successfully.
- NCNN CPU ARM64 workflow run `51954633221`: pinned NCNN revision `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`, CPU/OpenMP on, Vulkan off; Python regressions and Gradle tests/lint passed; APK package/backend checks and upload passed. APK SHA-256: `bc9b348b24f7b4d9642108586bf41f1996652f6bd20941fbff284460336124e6`.
- NCNN Vulkan ARM64 workflow run `51954633347`, attempt 2: pinned NCNN revision above, Vulkan/SimpleVK/OpenMP on; Python regressions and Gradle tests/lint passed; Vulkan package checks and upload passed. Attempt 1 encountered Maven Central HTTP 429; attempt 2 succeeded. APK SHA-256: `61e2e3e0a6b6c331a7948935c5fb8d53d031eeee6bbce00842d4db780501845b`.
- Both APKs are debug install-test builds for `com.facefusion.mobile.debug`; QNN is disabled. The later documentation-only `main` commit `2f8e3283165ad0d84ca871e2352ca0a941bfee0e` also passed Android CPU/JVM run `51955877703`.

These are hosted CI results, not physical-device acceptance. Realme RMX5303 model initialization, still-image identity transfer, video finalization, memory/thermal behavior, batch/live flows, and licensing remain open.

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
