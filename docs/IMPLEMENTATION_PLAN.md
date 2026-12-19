# Potara Face Fission — Execution & Implementation Plan

**Repository:** https://github.com/samredwings/Potara_Face_Fission
**Branch policy:** `main` only; no feature branches; no force-push.
**Current baseline:** `feef71db1f0a50c521bee60b4ba82d673158fec2` (`fix(api): isolate video uploads and rate limit clients`, 2026-12-19).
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

GitHub Actions for `feef71d` completed successfully: tests/lint, ARM64 NCNN CPU APK and ARM64 NCNN Vulkan APK. Both APK artifacts were tied to `feef71d`. The later cancellation commit-boundary patch in the current worktree is not part of those APKs; its own CI must complete before distributing a build as current.

## 4. Release milestones and priorities

| Milestone | Priority | Scope | Exit condition | Current status |
|---|---:|---|---|---|
| M1 — Deterministic face assignment | P0 | Analysis-only preparation, explicit person/source assignment, save/lock, cached identity reuse, Swap Now | Transition tests plus still/video acceptance on target handset; no implicit swap or reassignment | Core source workflow present; central state-machine abstraction and device acceptance open |
| M2 — Video hard stop | P0 | Abort active segment, stop/release media resources, clean uncommitted output, terminal CANCELLED | Codec/device cancellation tests; no partial final output; Pause/Resume remains correct | Source path and unit-level resource/control tests present; hardware cancellation acceptance open |
| M3 — Device regression and UX | P0 | Install current CPU/Vulkan builds; still/video assignment, pause, cancel, resume, gallery and diagnostics | User acceptance on realme RMX5303; record actual build, logs, FPS, PSS and thermal data | Not run in this environment |
| M4 — AlphaFace experimental swapper | P1 | Model contract, reference parity, NCNN then QNN packaging and selector | Model-specific parity and device quality/performance; HyperSwap fallback | Not started; blocked on M1–M3 |
| M5 — FaceFusion feature audit/ports | P1/P2 | Rank expression restoration, masks, detector/landmarker options and other processors | Each port has license review, mobile model plan, test oracle and device budget | Backlog |
| M6 — Reliability backlog | P1 | Re-audit remaining findings from `POTARA_AUDIT_FINAL.md` against current main | Each finding fixed or accepted with rationale and regression proof | F-12 fixed; remaining audit items need revalidation |
| M7 — Performance and release | P1 | CPU/QNN/Vulkan, memory, thermal and video throughput; packaging/docs | Reproducible build, device matrix and measured release limits | Historical measurements only; fresh target-device measurements open |

M1–M3 remain the release-critical path. Do not begin AlphaFace or broad upstream feature ports before these milestones are accepted.

## 5. Immediate execution queue

### P0 — next

1. **Run the current GitHub Actions workflows for `feef71d` to completion.** Confirm tests/lint, CPU ARM64 APK and Vulkan ARM64 APK jobs independently; download and hash only artifacts from this commit.
2. **Assignment transition regression.** Add focused tests for target/source revision invalidation, person selection without assignment, source selection without assignment, explicit assign, Keep Original, Save lock and Edit unlock. Reuse pure policy/state helpers where possible; avoid Compose tests that only duplicate implementation details.
3. **<escape>DONE</escape> Cancellation commit-boundary regression.** Added a testable artifact-discard seam and checks after segment inspection, rename/fsync and hashing, before manifest commit. The focused regression verifies cancelled artifacts are deleted and active-job artifacts are preserved. Hardware MediaCodec acceptance remains open.
4. **Physical handset acceptance on realme RMX5303 / Android 16.** Test still: select target → detect → assign two or more people → Save → verify locked → Swap Now → save result. Test video: same assignments → Swap Now → Pause → Resume → Cancel during native frame work → verify CANCELLED, no final output, no stuck notification, and a subsequent new job succeeds. Capture bug report/run log and thermal/memory readings.
5. **Update the plan with observed results only.** If the handset is unavailable, leave M3 open; do not substitute emulator timing as handset performance.

### P1 — after P0

- Re-open the final audit and reclassify each F-01…F-30 against current source; older audit statements may be stale.
- Complete the API F-12 CI/device stress proof and review the next highest-impact API findings before changing them.
- Evaluate AlphaFace only with its own preprocessing, embedding, weight and license contract; retain HyperSwap as fallback.
- Measure CPU, Vulkan and QNN separately on the actual target hardware. Do not infer NPU availability from a build variant.

## 6. Verification record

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

The Android Gradle test/lint/Release Kotlin compile command completed successfully on the current worktree. Python regressions were run separately from `work/android/` and passed 203/203. GitHub CI for the parent `feef71d` passed and produced CPU/Vulkan APKs; those artifacts do not contain the uncommitted cancellation patch. These are sandbox/host results, not realme device results. No APK for the cancellation patch is claimed until its own CI completes.

### Existing focused tests

- `FaceAssignmentPolicyTest`: complete assignment validation, Keep Original, invalid source rejection, immutable snapshot and revision invalidation.
- `VideoJobControlTest`: cancellation is distinct from pause, clears pause, and reset isolates the next job.
- `VideoJobCancellationTest`: a cancel observed before segment commit deletes the uncommitted artifact; an active job leaves it available for commit.
- `MediaResourceScopeTest`: reverse-order stop/release and cleanup continuation after vendor failures.

### Device limitations

No realme RMX5303 is attached to this execution environment. Any emulator or x86_64 sandbox result must be labelled as such. The proprietary QNN/QAIRT SDK may also be unavailable in CI; a CPU or Vulkan APK does not establish QNN/HTP execution.

---

## 7. Change-control checklist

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
