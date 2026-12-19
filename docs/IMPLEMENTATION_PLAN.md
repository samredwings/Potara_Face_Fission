# Potara Face Fission — Execution & Implementation Plan

**Repository:** https://github.com/samredwings/Potara_Face_Fission
**Branch policy:** `main` only; no feature branches; no force-push.
**Last CI-verified baseline:** `8a633a04bfe0bdb39f3e3ae61cda8e381117bb84` (`fix(video): abort cancelled segments before durable commit`, 2026-12-19). The current worktree adds F-08/F-17/F-22/F-27 remediation and an explicit hosted-upload consent hostname; this patch must receive its own CI run before its APKs are distributed.
**App baseline:** `0.9.50-mic-debug`, versionCode 128.
**Platform:** Android ARM64; Kotlin/Compose, JNI/C++, NCNN CPU/Vulkan and native Qualcomm QNN paths.
**Status:** M1/M2 implementation is present in source. Source-level and unit-test evidence is recorded below. Physical-device acceptance on the realme RMX5303 remains open. This document is the active execution plan; older roadmap history is retained in `DEVELOPMENT_ROADMAP.md`.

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
- Person selection and source selection are separate from assignment. Neither selection action may mutate an existing person mapping.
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

**Remaining M1 gap:** state is represented by existing Activity/UI flags plus `SavedFaceAssignments`; there is not yet one central enum-based assignment state machine. Do not claim M1.1 complete. Before adding a state-machine abstraction, add tests around the existing user-visible transitions and only refactor if those tests show a real consistency gap.

### 3.2 Video pause and hard-stop cancellation

Inspected in `VideoJobService.kt`, `VideoJobRunner.kt`, `VideoSwapper.kt`, `MediaResourceScope.kt` and their tests:

- Pause is a checkpoint request. The current segment is finalized and committed before the job enters PAUSED; the UI says “Finishing the current segment before pausing”.
- Cancel sets an independent atomic flag and clears a pending pause request. It is not translated into pause.
- `VideoSwapper` checks cancellation before starting more frame work, after decoder output, immediately after native inference returns, during encoder draining/finalization, and in audio conversion/copy loops. The current native inference is the non-preemptible unit; after it returns, the frame is not fed to the encoder.
- Cancellation throws `VideoSwapCancelledException`, exits the normal successful muxer-finalization path, and reaches `finally` cleanup.
- `MediaResourceScope` stops/releases muxer and codecs and releases extractors in reverse acquisition order. Cleanup continues if an individual vendor stop/release throws. The tracking-period override is reset in `finally`.
- `VideoJobRunner` removes the active `.partial.mp4` on cancellation and removes temporary assembly/final output if cancellation arrives during final assembly. It now rechecks cancellation after MP4 inspection, after segment rename/fsync, and after hashing but before adding the segment to the manifest. A cancellation observed before that durable manifest commit deletes the candidate artifact. Only a stopped, inspected, synced and renamed segment that passes the final cancellation boundary is listed in the manifest.
- Earlier committed segments remain in the cancelled job directory by design. The Library labels the state CANCELLED and exposes Remove; removing the job deletes its directory.
- User cancellation becomes terminal CANCELLED. Android foreground-service timeout is distinguished and remains RECOVERABLE.

**Remaining M2 proof:** unit tests cover cancellation flags, resource-scope cleanup and the cancellation-aware artifact-discard boundary, but there is no automated end-to-end MediaCodec cancellation test in the JVM suite. Cancellation during real hardware codec work, native inference, audio transcode and final assembly must be exercised on an Android device. Confirm that no partial final MP4 appears and that a subsequent job can acquire the native pipeline.

### 3.3 API reliability

Commit `feef71d` closes audit item F-12 in `ApiServer.kt`:

- One `/swap_video` upload permit is acquired without waiting, before the request body is read; a competing upload receives HTTP 503.
- A bounded per-address token bucket returns HTTP 429 when a client exceeds the configured burst/refill policy.
- Request cleanup releases the permit on success and exceptional/partial upload paths.
- Integration tests cover slow-upload isolation, health availability, second-upload rejection, rate limiting and permit cleanup.

The parent `feef71d` CI passed tests/lint and produced CPU/Vulkan ARM64 APKs. The later `8a633a0` CI also passed Android CPU/JVM checks and both ARM64 NCNN APK workflows. Its artifacts are documented in the release handoff section below. The current worktree's next patch is not in those APKs; its own CI must complete before distributing a build as current.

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
| F-08 HF token sent to Space | Fix in current worktree | Token header is now host-scoped to exact `huggingface.co`; tests reject the public `*.hf.space` host and lookalikes. Awaiting this patch's CI. |
| F-09 remote image consent/decode | Closed with UX improvement in current worktree | Consent now names both selected images and exact Space hostname; uploads/results have byte and decoded-pixel limits. |
| F-10 manifest trust | Partially closed | App-pinned SHA-256 protects manifest metadata; signed manifest and independent tier/backend binding remain open. |
| F-11 HTTP reason phrase | Closed | Status phrases include 413/422/429/507 and safe fallback. |
| F-12 upload starvation | Closed | Non-waiting video permit and per-address rate limiter; CI passed. |
| F-13 server stop/release race | Closed | Worker shutdown wait plus bounded `PipeGuard` acquisition before native release. |
| F-14 pipeline guard ownership | Closed | Atomic owner and idempotent release behavior. |
| F-15 tier/backend binding | Open | Requires coordinated manifest schema change and refreshed pinned manifest; do not silently reinterpret hosted tiers. |
| F-16 native load race | Closed | `NativePipe.ensureLoaded()` is synchronized. |
| F-17 release test-key hook | Fix in current worktree | Removed mutable production `keyProviderForTests`; AES-GCM codec is tested with an explicit software key. Awaiting CI/release shrink check. |
| F-18 JSON control escaping | Closed | JSON encoder escapes all control characters. |
| F-19 editor query parsing | Closed | Query is decoded once and malformed editor values are rejected before body read. |
| F-20 request target parsing | Closed | Strict method/version/origin-form/path validation. |
| F-21 health information leak | Closed | Unauthenticated `/health` returns only `{"ok":true}`. |
| F-22 dead ContentGate messages | Fix in current worktree | Removed unreferenced inert Kotlin compatibility object and its tests; native ABI compatibility remains separate. Awaiting CI. |
| F-23 native CI coverage | Partially closed | CI compiles ARM64 C++ backend stubs and builds full CPU/Vulkan native APKs; no Android instrumentation/device job yet. |
| F-24 source-text tests vs behavior | Partially closed | 110 Kotlin/Robolectric tests exercise policies, draft transitions and HTTP integration; Python source-contract tests remain static and are not counted as behavioral tests. |
| F-25 release minify/symbols | Closed | Release enables R8/resource shrinking and keeps native symbols in a separate symbol archive. |
| F-26 camera/mic permissions | Accepted with rationale | Permissions are used by camera capture, voice recording and Live flows; they are not removable from the app merely because one build hides the Live tab. |
| F-27 API service six-hour dataSync cap | Fix in current worktree | API listener is declared `specialUse` with a service subtype and required permission; Play Console use-case declaration is required if distributed through Google Play. Awaiting CI/device start-stop verification. |
| F-28 `largeHeap` | Open pending device evidence | Retained until F-01-safe build is measured on the target phone; removing it blindly could regress native model headroom. |
| F-29 server restart after stop | Closed | Restart on a stopped instance fails loudly rather than accepting connections with a dead executor. |
| F-30 video free-space handling | Closed | `videoTempDir` checks usable space and returns 507 before staging; tests cover low-space admission. |

### Verified APKs from `8a633a0` (not the current worktree patch)

- CPU NCNN ARM64, Vulkan OFF, OpenMP ON, QNN OFF. SHA-256: `5cdff9aedeb5ae7491e233e4045bb91c12aad0916c3c31095e05664e427f8adb`.
- Vulkan NCNN ARM64, Vulkan/SimpleVK ON, OpenMP ON, QNN OFF. SHA-256: `3eb451bfbb595e478cf72aa8c1836a844631595b24aea0b352503fb5c62346f9`.
- Both artifacts were built from commit `8a633a04bfe0bdb39f3e3ae61cda8e381117bb84`; neither includes the current uncommitted audit patch.

## 5. Release milestones and priorities

| Milestone | Priority | Scope | Exit condition | Current status |
|---|---:|---|---|---|
| M1 — Deterministic face assignment | P0 | Analysis-only preparation, explicit person/source assignment, save/lock, cached identity reuse, Swap Now | Transition tests plus still/video acceptance on target handset; no implicit swap or reassignment | Core source workflow present; pure draft-transition policy now guards person/source selection vs explicit assignment with tests; central enum state-machine abstraction and device acceptance open |
| M2 — Video hard stop | P0 | Abort active segment, stop/release media resources, clean uncommitted output, terminal CANCELLED | Codec/device cancellation tests; no partial final output; Pause/Resume remains correct | Source path and unit-level resource/control tests present; hardware cancellation acceptance open |
| M3 — Device regression and UX | P0 | Install current CPU/Vulkan builds; still/video assignment, pause, cancel, resume, gallery and diagnostics | User acceptance on realme RMX5303; record actual build, logs, FPS, PSS and thermal data | Not run in this environment |
| M4 — AlphaFace experimental swapper | P1 | Model contract, reference parity, NCNN then QNN packaging and selector | Model-specific parity and device quality/performance; HyperSwap fallback | Not started; blocked on M1–M3 |
| M5 — FaceFusion feature audit/ports | P1/P2 | Rank expression restoration, masks, detector/landmarker options and other processors | Each port has license review, mobile model plan, test oracle and device budget | Backlog |
| M6 — Reliability backlog | P1 | Re-audit remaining findings from `POTARA_AUDIT_FINAL.md` against current main | Each finding fixed or accepted with rationale and regression proof | F-01…F-14/F-16/F-18…F-21/F-25/F-29/F-30 closed; F-08/F-17/F-22/F-27 patch awaiting CI; F-15/F-23/F-24/F-28 residual |
| M7 — Performance and release | P1 | CPU/QNN/Vulkan, memory, thermal and video throughput; packaging/docs | Reproducible build, device matrix and measured release limits | Historical measurements only; fresh target-device measurements open |

M1–M3 remain the release-critical path. Do not begin AlphaFace or broad upstream feature ports before these milestones are accepted.

## 6. Immediate execution queue

### P0 — next

1. **Run GitHub Actions for the current audit patch to completion.** Confirm Android CPU/JVM checks, native stub compile, CPU ARM64 APK and Vulkan ARM64 APK jobs independently; download and hash only artifacts from that exact commit.
2. **<escape>DONE</escape> Assignment transition regression.** `FaceAssignmentDraftPolicyTest` now covers person selection without assignment, source selection without assignment, explicit assignment to one person, Keep Original and invalid indices. Existing `FaceAssignmentPolicyTest` covers completeness, immutable snapshot and revision invalidation. Save/lock/Edit remain guarded by the Activity state and still require handset acceptance.
3. **<escape>DONE</escape> Cancellation commit-boundary regression.** Added a testable artifact-discard seam and checks after segment inspection, rename/fsync and hashing, before manifest commit. The focused regression verifies cancelled artifacts are deleted and active-job artifacts are preserved. Hardware MediaCodec acceptance remains open.
4. **Physical handset acceptance on realme RMX5303 / Android 16.** Test still: select target → detect → assign two or more people → Save → verify locked → Swap Now → save result. Test video: same assignments → Swap Now → Pause → Resume → Cancel during native frame work → verify CANCELLED, no final output, no stuck notification, and a subsequent new job succeeds. Capture bug report/run log and thermal/memory readings.
5. **Update the plan with observed results only.** If the handset is unavailable, leave M3 open; do not substitute emulator timing as handset performance.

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

The latest fully verified parent commit `8a633a0` passed GitHub Android CPU/JVM checks, CPU ARM64 APK and Vulkan ARM64 APK workflows. Its artifacts and hashes are recorded in Section 4. The current audit patch has now passed local Python (204/204), Kotlin/Robolectric (110 tests, 0 failures), lint (0 errors, 90 warnings, 41 informational) and Release Kotlin compilation; its CI/APKs are not yet complete. These are sandbox/host results, not realme device results.

### Existing focused tests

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
