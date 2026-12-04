# Testing strategy

## Automated layers

| Layer | Current result | Coverage |
|---|---:|---|
| Python regression suite | 52/52 | Source contracts, API framing/security, model/resource invariants, hosted BFS checks |
| Kotlin/Robolectric | 14/14 | UI/service and parser-facing behavior |
| Android lint | 0 errors, 69 warnings | Full lintDebug; warnings remain visible |
| CPU-only Debug APK | Built | Native CMake + packaging |
| CPU-only unsigned Release APK | Built | Release compile/package/lint-vital; no production keystore |
| CI Gradle command | Passed locally | testDebugUnitTest, lintDebug, compileReleaseKotlin, excluding QNN stage |
| Hosted GitHub Actions | v4 rerun pending | Initial v3 run failed because Google removed legacy SDK tools package |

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
