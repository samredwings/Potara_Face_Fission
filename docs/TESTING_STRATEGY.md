# Testing strategy

## Automated layers

| Layer | Current result | Coverage |
|---|---:|---|
| Python regression suite | **154/154** | Source contracts, API framing/security, manifest integrity, hosted BFS, JNI/media lifecycle and CPU-build checks |
| Kotlin/Robolectric | **68/68** | 16 JUnit/Robolectric suites including BFS mode/payload, audio bounds, even-frame crop, media resource cleanup and manifest pinning |
| Android lint | **0 errors, 73 warnings** | `:app:lintDebug`; warnings remain visible and are not reported as zero |
| Debug/Release Kotlin compile | **Passed** | `:app:compileDebugKotlin :app:compileReleaseKotlin -x qnnStage` |
| Release R8/resource shrinking | **Passed** | `:app:minifyReleaseWithR8 :app:shrinkReleaseRes -x qnnStage`; this is not a complete backend-enabled APK assembly |
| Android ARM64 native CMake compile | **Passed** | NDK 27.2.12479018, `FF_COMPILE_ONLY=ON`, explicit QNN/NCNN stubs; JNI and full shared pipeline sources compile/link |
| Host native buffer regression | **Passed** | `ffjni_buffer_test.cpp`: I420 parity/size, YUV plane stride/capacity, and 64M-pixel boundary |
| Hosted GitHub Actions | See latest commit check status | Workflow runs Python, ARM64 JNI compile-only, Robolectric, lint and Release Kotlin compile |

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
