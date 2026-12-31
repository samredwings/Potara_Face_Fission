# Potara Face Fission — Execution & Implementation Plan

**Repository:** https://github.com/samredwings/Potara_Face_Fission
**Branch policy:** `main` only; no feature branches; no force-push.
**Latest CI-verified code commit:** `f5a53312883a51720975da9a3a918905e63fd7c7` (`fix(video): close encoder input images promptly`, 2026-12-26). All three GitHub Actions workflows passed on this exact code commit: Android CPU/JVM checks (Python regressions, ARM64 native-stub compile, Kotlin/Robolectric tests, Debug lint and Release Kotlin compilation); NCNN CPU ARM64 APK (pinned NCNN CPU/OpenMP build, Gradle tests/lint/APK assembly, backend/package verification and artifact upload); NCNN Vulkan ARM64 APK (pinned NCNN Vulkan/SimpleVK/OpenMP build, Gradle tests/lint/APK assembly, backend/package verification and artifact upload). Runs: Android CPU/JVM `51979717867`; CPU APK `51979717900`; Vulkan APK `51979717857`. CPU APK SHA-256: `ba5bccc7e65ec006e8a2b8cdb1043b62819be6deba2c56d05b6e6b285150e4a9`, artifact ID `17924905871`. Vulkan APK SHA-256: `dd86f92bc94fc0ca66550acd1a38934f6ddf880bb24d2fb02c1c59a72a04b0e7`, artifact ID `17924727900`. Both are debug install-test builds named `potara-face-fission-0.9.57-debug.apk`, package `com.facefusion.mobile.debug`, versionCode 135, ARM64 and NCNN revision `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`; QNN is disabled. CPU uses Vulkan OFF/OpenMP ON; Vulkan build uses Vulkan/SimpleVK/OpenMP ON. The follow-up documentation-only `main` commit `7c37dbdb2e3b0e25babf7ee06959cc1afe914b3a` also passed Android CPU/JVM run `51979741713` (216 Python regressions, ARM64 native-stub compile, Kotlin/Robolectric, lint and Release Kotlin compilation). Artifact links: [CPU workflow](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979717900), [Vulkan workflow](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979717857), [latest main CPU/JVM workflow](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51979741713). The artifacts are temporary GitHub Actions artifacts (14-day retention), not signed release APKs. Physical RMX5303 acceptance remains separate and open; CI does not establish handset model initialization, image/video inference, memory, thermal, Live or batch behavior.
**App baseline:** `0.9.57`, versionCode 135.
**Platform:** Android ARM64; Kotlin/Compose, JNI/C++, NCNN CPU/Vulkan and native Qualcomm QNN paths.
**Status:** M1/M2 code paths and source-level regression coverage are present. M1 now has one centralized `DISABLED` / `EDITING` / `ASSIGNING` session owner; M2 now includes encoder EOS retry/drain and prompt input-Image closure. Target-device acceptance for M1/M2 remains open. This document is the active execution plan; older roadmap history is retained in `DEVELOPMENT_ROADMAP.md`.
---

## 1. Product outcome

Make Potara a dependable Android face-processing application with predictable user intent, reliable job lifecycle, compatible models, and measured mobile performance.

The face-swap workflow must be explicit:

1. Choose a target.
2. Detect and show target faces without swapping.
3. Warm required models without generating a result.
4. Assign each detected person to a source or **Keep Original**.
5. Save and lock the assignment map.
6. Press **Swap Now** to execute one operation.
7. Reopen assignments only through **Edit Assignments**.

For video, **Cancel means hard stop**. Stop feeding frames at the next safe return from blocking native/media work, abort the active uncommitted segment, tear down media/native resources, and do not publish a partial final video. Pause remains a separate segment-checkpoint operation. Previously committed segments are intentionally retained on cancellation; the current UI states this explicitly and the user can remove the terminal job to delete its job directory.

## 2. Engineering rules

- Work on `main` only. Never create branches or force-push.
- Fetch and inspect current `origin/main` before implementation.
- Keep the existing QNN/NCNN architecture. Do not add ONNX Runtime Android without a separately measured proposal.
- Keep HyperSwap as the stable default. AlphaFace remains experimental until model-specific reference and device validation pass.
- Do not copy desktop Python processors into Android without native model/pre/post-processing, license review and a test oracle.
- Target analysis and swap execution are separate operations; target selection must not silently change the output.
- Tapping a target person only highlights them. While a person is highlighted, tapping a source explicitly reassigns that one person; with no person selected, source selection only changes the brush for a later Assign action. Other person mappings must remain untouched.
- Reuse target identity analysis for the frozen snapshot; do not repeat detector/landmarker/recognizer work on every assignment tap.
- Every behavior change follows test-first development: failing regression, minimal fix, focused tests, full suite.
- Never commit model weights, user media, SDKs, credentials or signing keys.
- Record commands, evidence and limitations. Do not claim a physical-device result from an emulator or source inspection.

## 3. Current verified source state

### 3.1 Face assignment and explicit execution

Inspected in `MainActivity.kt`, `SwapScreen.kt`, `PreviewEngine.kt`, `NativePipe.kt` and `FaceAssignmentPolicy.kt`:

- Target preparation and model warm-up call the preview refresh with `performSwap = false`; the original target remains visible and the status asks the user to review/save assignments before Swap Now.
- The person row displays numbered face thumbnails and a source/Keep Original badge. Tapping a person selects it; it does not assign it.
- Source-row selection updates the active source slot only. It does not apply that source to the highlighted person.
- **Assign to selected person** and **Keep Original** are explicit actions.
- Save validates that every detected person has a mapping, rejects missing source slots, and snapshots target/source revisions. A saved snapshot locks editing; Edit Assignments unlocks it.
- Source-list and target revision changes invalidate the saved snapshot.
- Still-image Swap Now calls the actual swap path. Video Swap Now creates the durable background job and copies the saved per-person identity/source assignments into its manifest.
- `NativePipe.analyseFaceIdentities()` returns detected boxes with normalized 512-float embeddings. Kotlin maps them to the displayed people and caches the identity map for the frozen target snapshot. Later assignment taps reuse this cache.

**M1 source-state closure:** `FaceAssignmentSession` is the single Compose-state owner for mode, phase (`DISABLED`, `EDITING`, `ASSIGNING`), draft mappings, saved lock, per-person embeddings and the snapshot identity cache. `FaceAssignmentSessionPolicy` validates selection/assignment transitions, serializes the native assignment window, requires one finite 512-float identity for every mapped person before Save, and makes Save/Edit/Clear/Disable atomic session transitions. `MainActivity` routes the user-visible transitions through this policy. Focused tests cover these transitions and invalid identity/lock cases. M1 still requires realme handset acceptance for still and video flows; source/unit tests do not close that device gate.

### 3.2 Video pause and hard-stop cancellation

Inspected in `VideoJobService.kt`, `VideoJobRunner.kt`, `VideoSwapper.kt`, `MediaResourceScope.kt` and their tests:

- Pause is a checkpoint request. The current segment is finalized and committed before the job enters PAUSED; the UI says “Finishing the current segment before pausing”.
- Cancel sets an independent atomic flag and clears a pending pause request. It is not translated into pause.
- `VideoSwapper` checks cancellation before starting more frame work, after decoder output, immediately after native inference returns, during encoder draining/finalization, and in audio conversion/copy loops. The current native inference is the non-preemptible unit; after it returns, the frame is not fed to the encoder.
- **Encoder EOS submission regression fixed in this patch:** the old `signalEncoderEOS()` asked for one encoder input slot and silently skipped `BUFFER_FLAG_END_OF_STREAM` if the codec returned `INFO_TRY_AGAIN_LATER`. The finalizer then waited for an output EOS that had never been requested and failed with `video encoder did not finish finalizing within 60 seconds`. `VideoEncoderEosSubmitter` now retries until an input slot is available, drains pending encoder output between retries (so output release can free input capacity), checks cancellation, logs the wait and fails with a distinct bounded 15-second input-EOS submission error. Once queued, the existing 60-second output-EOS finalization remains a separate guard.
- **Encoder input-Image lifetime fixed and CI-verified in `f5a5331`:** the shared `queueBgrFrame()` path now closes each `getInputImage()` wrapper immediately after plane conversion and before `queueInputBuffer()`. It preserves the packed I420 ByteBuffer fallback. Regression tests cover close-before-queue ordering, closure when plane conversion throws, and the absent-Image fallback. The fix applies to both Video Swapper and Live Recorder because they share `EncoderFeed`. This is a verified resource-lifecycle defect and a plausible contributor to codec stalls; it is **not** proof that it caused the RMX5303 60-second finalization timeout. That requires a repeat run on the handset.
- Cancellation throws `VideoSwapCancelledException`, exits the normal successful muxer-finalization path, and reaches `finally` cleanup.
- `MediaResourceScope` stops/releases muxer and codecs and releases extractors in reverse acquisition order. Cleanup continues if an individual vendor stop/release throws. The tracking-period override is reset in `finally`.
- `VideoJobRunner` removes the active `.partial.mp4` on cancellation and removes temporary assembly/final output if cancellation arrives during final assembly. It now rechecks cancellation after MP4 inspection, after segment rename/fsync, and after hashing but before adding the segment to the manifest. A cancellation observed before that durable manifest commit deletes the candidate artifact. Only a stopped, inspected, synced and renamed segment that passes the final cancellation boundary is listed in the manifest.
- Earlier committed segments remain in the cancelled job directory by design. The Library labels the state CANCELLED and exposes Remove; removing the job deletes its directory.
- User cancellation becomes terminal CANCELLED. Android foreground-service timeout is distinguished and remains RECOVERABLE.

**Remaining M2 proof:** encoder EOS retry/drain and encoder input-Image closure are now regression-tested and CI-verified; the exact `f5a5331` CPU/JVM, NCNN CPU APK and NCNN Vulkan APK workflows all passed. Unit tests cover cancellation flags, resource-scope cleanup and the cancellation-aware artifact-discard boundary, but there is no automated end-to-end MediaCodec cancellation test in the JVM suite. Cancellation during real hardware codec work, native inference, audio transcode and final assembly must be exercised on the RMX5303. The handset rerun must confirm whether the original 60-second finalization timeout is gone, that no partial final MP4 appears after Cancel, and that a subsequent job can acquire the native pipeline.

### 3.3 API reliability

Commit `feef71d` closes audit item F-12 in `ApiServer.kt`:

- One `/swap_video` upload permit is acquired without waiting, before the request body is read; a competing upload receives HTTP 503.
- A bounded per-address token bucket returns HTTP 429 when a client exceeds the configured burst/refill policy.
- Request cleanup releases the permit on success and exceptional/partial upload paths.
- Integration tests cover slow-upload isolation, health availability, second-upload rejection, rate limiting and permit cleanup.

The `582482d` main commit passed Android CPU/JVM checks and both ARM64 NCNN APK workflows; its exact artifact hashes and build identities are recorded below. The artifacts contain the centralized M1 session-state implementation but are debug builds; they do not replace physical handset acceptance or a signed release.

## 4. Audit reconciliation (2026-12-19)

The uploaded `POTARA_AUDIT_FINAL.md` is an older point-in-time audit. The following status is based on re-reading current `main` source, tests and CI rather than copying the old `unchanged` labels.

| Finding | Current status | Evidence / remaining work |
|---|---|---|
| F-01 image decode bomb | Closed | `ApiImageDecodePolicy` bounds decoded pixels and edge before allocation; 413 path is covered. |
| F-02 video temp collision | Closed | Unique files under `filesDir/tmp`, single upload admission, cleanup tests. |
| F-03 JNI exception boundary | Closed | Native entrypoints use guarded exception boundaries. |
| F-04 JNI short buffers | Closed | Length/capacity checks precede reads and copies. |
| F-05 dimension overflow | Closed | Shared checked frame-pixel budget used by image conversion entrypoints. |
| F-06 LAN authentication | Closed | Per-start token, constant-time comparison, Host allow-list and same-origin POST checks. |
| F-07 warm source race | Closed | Immutable `ApiWarmSource` snapshot; source is read once and tied to the pipeline guard. |
| F-08 HF token sent to Space | Closed in `1ce92b2` | Token header is host-scoped to exact `huggingface.co`; Kotlin and Python regressions reject the public `*.hf.space` host and lookalikes; CI passed. |
| F-09 remote image consent/decode | Closed | Consent names the exact Space hostname and selected image roles; uploads/results have byte and decoded-pixel limits. |
| F-10 manifest trust | Partially closed | App-pinned SHA-256 protects manifest metadata; signed manifest and independent tier/backend binding remain open. |
| F-11 HTTP reason phrase | Closed | Status phrases include 413/422/429/507 and safe fallback. |
| F-12 upload starvation | Closed | Non-waiting video permit and per-address rate limiter; CI passed. |
| F-13 server stop/release race | Closed | Worker shutdown wait plus bounded `PipeGuard` acquisition before native release. |
| F-14 pipeline guard ownership | Closed | Atomic owner and idempotent release behavior. |
| F-15 tier/backend binding | Implemented — parser/CPU CI verified; device pending | App-owned schema-v2 inventory has explicit backend/tier pairs, pinned provenance and manifest SHA-256. Kotlin/Robolectric parser tests and the final NCNN CPU APK workflow passed. Real-device model download/load validation remains open. |
| F-16 native load race | Closed | `NativePipe.ensureLoaded()` is synchronized. |
| F-17 release test-key hook | Closed in `1ce92b2` | Removed mutable production `keyProviderForTests`; AES-GCM codec is tested with an explicit software key; Android CI/lint/release Kotlin checks passed. |
| F-18 JSON control escaping | Closed | JSON encoder escapes all control characters. |
| F-19 editor query parsing | Closed | Query is decoded once and malformed editor values are rejected before body read. |
| F-20 request target parsing | Closed | Strict method/version/origin-form/path validation. |
| F-21 health information leak | Closed | Unauthenticated `/health` returns only `{"ok":true}`. |
| F-22 dead ContentGate messages | Closed in `1ce92b2` | Removed unreferenced inert Kotlin compatibility object and its tests; native ABI compatibility remains separate; CI passed. |
| F-23 native CI coverage | Partially closed | CI compiles ARM64 C++ backend stubs and builds full CPU/Vulkan native APKs; no Android instrumentation/device job yet. |
| F-24 source-text tests vs behavior | Partially closed | 121 Kotlin/Robolectric tests exercise policies, centralized assignment sessions and HTTP integration; Python source-contract tests remain static and are not counted as behavioral tests. |
| F-25 release minify/symbols | Closed | Release enables R8/resource shrinking and keeps native symbols in a separate symbol archive. |
| F-26 camera/mic permissions | Accepted with rationale | Permissions are used by camera capture, voice recording and Live flows; they are not removable from the app merely because one build hides the Live tab. |
| F-27 API service six-hour dataSync cap | Code fix CI-verified in `1ce92b2` | API listener is declared `specialUse` with a service subtype and required permission. Android lifecycle on the target phone is unverified; Play Console use-case declaration/review is required for Google Play distribution. |
| F-28 `largeHeap` | Open pending device evidence | Retained until F-01-safe build is measured on the target phone; removing it blindly could regress native model headroom. |
| F-29 server restart after stop | Closed | Restart on a stopped instance fails loudly rather than accepting connections with a dead executor. |
| F-30 video free-space handling | Closed | `videoTempDir` checks usable space and returns 507 before staging; tests cover low-space admission. |

### Latest CI-verified CPU APK from `bcb66d2`

- CPU NCNN ARM64, Vulkan OFF, OpenMP ON, QNN OFF. `potara-face-fission-0.9.57-debug.apk`; versionCode 135; SHA-256: `bc9b348b24f7b4d9642108586bf41f1996652f6bd20941fbff284460336124e6`.
- Workflow artifact: `potara-face-fission-ncnn-cpu-arm64-debug` (artifact ID `17915161632`; archive SHA-256 `6bd09da73194d25c53d2524e5284c7cf91b46ee6e6e5c269ff3d6904c74fc727`). The embedded `build-info.txt` records commit `bcb66d2c59320613e43bd1a473dde891cd9f0dcc`, NCNN commit `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`, ABI `arm64-v8a`, Vulkan OFF, OpenMP ON and QNN OFF.
- Android CPU/JVM workflow passed on this commit (216 Python regressions; native stub compile; Kotlin/Robolectric, lint and Release Kotlin compilation). NCNN CPU workflow passed and verified the ARM64 native library is present with no QNN runtime libraries. The Vulkan workflow's first attempt hit Maven Central HTTP 429 while resolving `nativeruntime-dist-compat-1.0.16.jar`; the failed job was retried after the CPU build populated Gradle's dependency cache and is currently pending completion. No Vulkan success is claimed until that retry completes.
- This APK is an install-test artifact, not a signed release or device-accepted build. The realme C71 install, model staging, native init, still-image identity check, and video acceptance remain open. The workflow run is [Build NCNN CPU Debug APK](https://github.com/samredwings/Potara_Face_Fission/actions/runs/51954633221).

### Earlier CI-verified APKs from `582482d`

- CPU NCNN ARM64, Vulkan OFF, OpenMP ON, QNN OFF. `potara-face-fission-0.9.50-debug.apk`; SHA-256: `0ac6a6d1e1ac1b80dcb62c12c6ffc0659f78b79893f7e7f125289d1545aeddfb`.
- Vulkan NCNN ARM64, Vulkan/SimpleVK ON, OpenMP ON, QNN OFF. `potara-face-fission-0.9.50-debug.apk`; SHA-256: `414d5c4c161e90d75f495035425a5ba32713af90c64f487c720fba362b2c2034`.
- Both artifacts were produced by successful GitHub Actions runs for commit `582482d38ba1fa42bcd898161a444e7bfc86a8a3`; the embedded `build-info.txt` names that exact commit and backend. APK ZIP integrity and ARM64 native-library contents were checked after download. The Vulkan build has a runtime detector-output comparison against CPU before GPU inference is trusted; it does not prove this particular handset's Vulkan driver works or accelerates inference.

### Earlier CI-verified APKs from `1ce92b2`

- CPU NCNN ARM64, Vulkan OFF, OpenMP ON, QNN OFF. SHA-256: `f347b4c059b447de9c31e59582509e6a957e3824e8309968dfab7501a139711c`.
- Vulkan NCNN ARM64, Vulkan/SimpleVK ON, OpenMP ON, QNN OFF. SHA-256: `9541189d2c910952f847b0ef06abee6cfec89679ddaa210dcfddfeea6815f505`.
- Both artifacts were built from commit `1ce92b24e9c03ead9192b457b056135d62a89dad`; they do not contain the M1 centralized session-state changes.

### Earlier verified APKs from `8a633a0`

- CPU NCNN ARM64, Vulkan OFF, OpenMP ON, QNN OFF. SHA-256: `5cdff9aedeb5ae7491e233e4045bb91c12aad0916c3c31095e05664e427f8adb`.
- Vulkan NCNN ARM64, Vulkan/SimpleVK ON, OpenMP ON, QNN OFF. SHA-256: `3eb451bfbb595e478cf72aa8c1836a844631595b24aea0b352503fb5c62346f9`.
- Both artifacts were built from commit `8a633a04bfe0bdb39f3e3ae61cda8e381117bb84`; neither includes `1ce92b2` or the current M1 session change.

## 5. Release milestones and priorities

**Signed release pipeline:** A manual, secret-backed NCNN CPU release workflow is available in `.github/workflows/signed-cpu-release.yml`. It is deliberately gated on a manual distribution-rights confirmation, installs the signing key only on the ephemeral runner, verifies the resulting APK signature and uploads an artifact. It is not release-verified until the repository's `production-release` environment is configured with the four signing secrets, the separate licence review is approved, and a successful signed build is produced. See [RELEASE_SIGNING.md](RELEASE_SIGNING.md). QNN/HTP is not packaged by this CPU profile.


| Milestone | Priority | Scope | Exit condition | Current status |
|---|---:|---|---|---|
| M1 — Deterministic face assignment | P0 | Analysis-only preparation, explicit person/source assignment, save/lock, cached identity reuse, Swap Now | Transition tests plus still/video acceptance on target handset; no implicit swap or reassignment | Central `FaceAssignmentSession` and enum transition policy committed in `582482d`; 121 Kotlin/Robolectric tests passed locally and Android CI passed; still/video acceptance on target handset remains open |
| M2 — Video hard stop | P0 | Abort active segment, stop/release media resources, clean uncommitted output, terminal CANCELLED | Codec/device cancellation tests; no partial final output; Pause/Resume remains correct | EOS retry/drain and input-Image lifecycle fixes are regression-tested and CI-verified; CPU/Vulkan install-test APKs built from `f5a5331`; RMX5303 finalization and hard-stop acceptance remain open |
| M3 — Device regression and UX | P0 | Install current CPU/Vulkan builds; still/video assignment, pause, cancel, resume, gallery and diagnostics | User acceptance on realme RMX5303; record actual build, logs, FPS, PSS and thermal data | CPU/Vulkan artifacts from `f5a5331` are ready; the CPU workflow now offers a verified parallel-install `com.facefusion.mobile.dev.debug` build to avoid uninstalling the existing app; physical RMX5303 tests remain open (see [DEVICE_ACCEPTANCE.md](DEVICE_ACCEPTANCE.md)) |
| M4 — AlphaFace experimental swapper | P1 | Model contract, reference parity, NCNN then QNN packaging and selector | Model-specific parity and device quality/performance; HyperSwap fallback | Not started; blocked on M1–M3 |
| M5 — FaceFusion feature audit/ports | P1/P2 | Rank expression restoration, masks, detector/landmarker options and other processors | Each port has license review, mobile model plan, test oracle and device budget | Backlog |
| M6 — Reliability backlog | P1 | Re-audit remaining findings from `POTARA_AUDIT_FINAL.md` against current main | Each finding fixed or accepted with rationale and regression proof | F-01…F-14/F-16…F-22/F-25/F-27/F-29/F-30 closed; F-26 accepted with rationale; F-15/F-23/F-24/F-28 residual |
| M7 — Performance and release | P1 | CPU/QNN/Vulkan, memory, thermal and video throughput; packaging/docs | Reproducible build, device matrix and measured release limits | Historical measurements only; fresh target-device measurements open |

M1–M3 remain the release-critical path. Do not begin AlphaFace or broad upstream feature ports before these milestones are accepted.

## 6. Immediate execution queue

### P0 — next

1. **<escape>DONE</escape> GitHub verification for M1 session commit `582482d`.** Android CPU/JVM, NCNN CPU ARM64 and NCNN Vulkan ARM64 workflows passed; the artifacts from that earlier commit were verified separately.
2. **<escape>DONE</escape> M1 centralized session.** `FaceAssignmentSessionPolicyTest` covers enable/disable/clear, selection independence, the exclusive native assignment phase, identity commit validation, save lock, explicit edit, cursor changes under lock and invalid/missing identity rejection. The existing draft and saved-policy tests cover per-person mappings, Keep Original and revision invalidation. Still/video acceptance on the handset remains open.
3. **<escape>DONE — exact CI verified</escape> Encoder EOS submission retry.** Reproduced the silent one-shot input-buffer failure with focused tests; replaced it with retry/drain, cancellation handling and a bounded 15-second timeout. The exact `f5a5331` Android CPU/JVM, NCNN CPU APK and NCNN Vulkan APK workflows all passed.
4. **<escape>DONE — exact CI verified</escape> Encoder input-Image lifecycle.** Shared `queueBgrFrame()` closes the writable Image after plane conversion and before queuing the input slot. Tests cover normal close-before-queue ordering, exception cleanup and absent-Image fallback. CPU and Vulkan APKs built and passed backend/package verification from `f5a5331`. The hardware timeout diagnosis is still open until the RMX5303 repeat run.
5. **<escape>DONE</escape> Cancellation commit-boundary regression.** Added a testable artifact-discard seam and checks after segment inspection, rename/fsync and hashing, before manifest commit. The focused regression verifies cancelled artifacts are deleted and active-job artifacts are preserved. Hardware MediaCodec acceptance remains open.
6. **Physical handset acceptance on realme RMX5303 / Android 16.** Follow [DEVICE_ACCEPTANCE.md](DEVICE_ACCEPTANCE.md). Use the manual NCNN CPU workflow with `parallel_install=true` (default) to install `com.facefusion.mobile.dev.debug` alongside the existing app; do not uninstall the existing package. Test still assignment, the formerly failing long video, encoder finalization, Pause/Resume, hard Cancel, output cleanup and a subsequent new job. Capture the bug report/run log, output duration/decodeability, FPS, PSS and thermals.
7. **Update the plan with observed results only.** If the handset is unavailable, leave M1–M3 device acceptance open; do not substitute emulator timing as handset performance.

### P1 — after P0

- Re-open the final audit and reclassify each F-01…F-30 against current source; older audit statements may be stale.
- Complete the API F-12 CI/device stress proof and review the next highest-impact API findings before changing them.
- Evaluate AlphaFace only with its own preprocessing, embedding, weight and license contract; retain HyperSwap as fallback.
- Measure CPU, Vulkan and QNN separately on the actual target hardware. Do not infer NPU availability from a build variant.

## 7. Verification record

### Local/source verification for the current worktree (based on `feef71d` plus the cancellation patch)

The pre-push ParallelSandbox run reported:

```text
./gradlew :app:testDebugUnitTest :app:lintDebug :app:compileReleaseKotlin -x qnnStage --no-daemon
python3 -m unittest discover -s tests -p 'test_*.py' -q
git diff --check
```

- Kotlin/Robolectric: 102 tests, 0 failures, 0 errors, 0 skipped (26 classes).
- Python regressions: 203/203 passed.
- `:app:lintDebug`: BUILD SUCCESSFUL; 0 errors, 90 warnings, 41 informational items.
- `:app:compileReleaseKotlin`: BUILD SUCCESSFUL.
- `git diff --check`: clean.

Commits `582482d` and the intervening source history retain their earlier verification records above. The encoder EOS retry/drain and input-Image lifecycle fixes are committed in `f5a53312883a51720975da9a3a918905e63fd7c7`, with follow-up documentation commit `7c37dbd`. Exact-commit `f5a5331` CI passed: Android CPU/JVM run `51979717867`; NCNN CPU ARM64 APK run `51979717900`; NCNN Vulkan ARM64 APK run `51979717857`. The Android CPU/JVM job passed Python regressions, ARM64 native-stub compilation, Kotlin/Robolectric tests, Debug lint and Release Kotlin compilation. Both APK workflows passed pinned NCNN build, Gradle tests/lint/assembly, native backend/package checks and artifact upload. CPU APK SHA-256: `ba5bccc7e65ec006e8a2b8cdb1043b62819be6deba2c56d05b6e6b285150e4a9` (artifact ID `17924905871`); Vulkan APK SHA-256: `dd86f92bc94fc0ca66550acd1a38934f6ddf880bb24d2fb02c1c59a72a04b0e7` (artifact ID `17924727900`). The docs-only current `main` head `7c37dbd` also passed Android CPU/JVM run `51979741713`, including 216 Python regressions, ARM64 native-stub compilation, Kotlin/Robolectric, lint and Release Kotlin compilation. Build/test evidence is host CI, not RMX5303 evidence. The resource-lifecycle fix is verified in CI but is not yet proven to resolve the handset's specific 60-second finalization failure. Physical MediaCodec cancellation/finalization and M1/M2 end-to-end acceptance remain open.

### Existing focused tests

- `VideoEncoderEosSubmitterTest`: a busy encoder input queue is retried while output buffers are drained; cancellation aborts the wait; input-EOS submission has a bounded timeout; a ready slot receives EOS exactly once.
- `FaceAssignmentSessionPolicyTest`: centralized disabled/editing/assigning lifecycle, selection, exclusive native assignment, identity validation, save/edit lock, clear/disable and source-cursor independence.
- `FaceAssignmentDraftPolicyTest`: person/source selection and explicit per-person assignment remain separate actions.
- `FaceAssignmentPolicyTest`: complete assignment validation, Keep Original, invalid source rejection, immutable snapshot and revision invalidation.
- `VideoJobControlTest`: cancellation is distinct from pause, clears pause, and reset isolates the next job.
- `VideoJobCancellationTest`: a cancel observed before segment commit deletes the uncommitted artifact; an active job leaves it available for commit.
- `MediaResourceScopeTest`: reverse-order stop/release and cleanup continuation after vendor failures.

### Device limitations

No realme RMX5303 is attached to this execution environment. Any emulator or x86_64 sandbox result must be labelled as such. The proprietary QNN/QAIRT SDK is not present in the verified CPU/Vulkan CI; the target RMX5303 uses UNISOC T7250, so Qualcomm QNN/HTP is not its acceleration path. The Vulkan APK does not establish that this phone supports or accelerates Vulkan inference.

---

## 8. Change-control checklist

Before every implementation commit:

- [ ] Confirm `git status` is clean and `HEAD` is on `main`.
- [ ] Write the regression test first for behavioral changes and observe it fail.
- [ ] Make the smallest change that satisfies the product contract.
- [ ] Run focused tests, then the complete documented test suite.
- [ ] Run lint/compilation and `git diff --check`.
- [ ] Inspect the diff for unrelated changes, model/media files, credentials and generated outputs.
- [ ] Update this plan and `docs/CHANGELOG.md` with evidence and remaining gaps.
- [ ] Commit directly to `main`; never create a branch or force-push.
- [ ] Verify remote commit and CI conclusions before reporting success.


---

## 2026-12-31 implementation update — PR #2 (CI/device acceptance pending)

### Multi-face assignment correction

- The revision-bound assignment map now accepts a subset of detected person indices. A missing person key means the target face is intentionally skipped; invalid person/source indices still fail.
- The UI labels unmapped detected faces as **SKIP**. Explicit Keep Original remains a separate saved assignment.
- Swap's native source resolution uses a Swap-only unassigned-skip flag for still-image preview and durable video jobs. Mode changes reset that flag; Live retains its existing frozen-default-source behavior.
- Regression coverage includes partial assignment, all faces skipped, out-of-range indices, session lock behavior, native no-swap fallback and video assignment restore.

### Video job delivery correction

- Added VideoJobAgent to own QUEUED → render/segment validation → DELIVERING → MediaStore publish → COMPLETED.
- Gallery publication is verified by byte count and final MP4 inspection. A stable job-ID display name makes retries idempotent; interrupted pending MediaStore rows are completed on retry.
- The job manifest persists the published MediaStore URI. Library > Jobs can open the published item or retry a delivery failure without re-rendering. The private MP4 remains available if publishing fails.
- CI must still validate this new service/state/API surface. Target-device gallery visibility and interrupted delivery recovery remain open.

### Image quality

- Added docs/IMAGE_QUALITY_ACCEPTANCE.md with a locked fixture strategy and measurements for identity, background preservation, geometry, mask edges, skipped-face invariance and final file integrity.
- Do not claim near-perfect output or change model/weight/mask defaults from the single historical emulator identity metric. Physical RMX5303 tests and representative consented before/source/after fixtures are still required.

### Build and verification state

- Candidate install-test identity: 0.9.59-dev / versionCode 137.
- This work is on PR #2 and has not been merged. GitHub Actions CPU/JVM checks are queued for the current head; no passing result or new APK is claimed.
- The earlier PR #1 CPU/JVM and CPU/Vulkan APK builds are not validation of these new changes.
