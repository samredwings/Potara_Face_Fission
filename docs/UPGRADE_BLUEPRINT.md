# Potara Face Fission — Upgrade Blueprint (NCNN / Android)

**Status:** Engineering plan, staged for evidence-based implementation.  
**Branch policy:** Direct commits to `main` only; never create a feature branch or force-push.  
**Baseline inspected:** 2026-12-08, repository `main` head `576d3527f25604d2d9c468e2e1e160da192a4713`.  
**Scope:** Upgrade the existing stable Android application incrementally. This is not a rewrite.

## Executive direction

The current code already has a shared runtime seam (`ffnn.h`) with QNN and NCNN backends, a multi-stage native face pipeline, model-path/tier logic, CPU-only packaging, and low-memory controls. The next upgrade should improve **memory survivability, runtime observability, benchmarkability, and model interchangeability** without destabilizing the proven pipeline.

Candidate-model research identified three *experimental* leads:
- **PFLD**: lightweight direct landmark regression; output is 98 coordinate pairs in the researched implementation, unlike current FAN heatmaps. Adapter and accuracy/geometry comparison required.
- **SCRFD**: multi-scale detection and NMS; the inspected sample does not provide the existing five-point landmark contract and uses multi-output decoding. Not a drop-in.
- **UltraFace**: compact detector candidate; inspected inference does not populate five landmarks despite a FaceInfo landmark field. Not a drop-in.

Do not replace detector or landmarker merely because a model is smaller. Preserve the present five-point geometry and alignment semantics. Model-code licenses and weight licenses are separate; unresolved model/checkpoint terms are a release blocker for any imported asset.

## Existing pipeline and stable seams

Native stages currently documented in `ffpipe.h`:
1. restrict/letterbox input and YOLOFace detection (640 square; decode 8400 anchors and NMS);
2. five-point-to-68 refinement (`fan_68_5`), then angle/alignment;
3. warp 256 and run 2DFAN4 heatmaps with soft-argmax;
4. warp 112 and ArcFace embedding;
5. warp 256 and HyperSwap;
6. box-mask compositing/paste-back; optional enhancer.

The backend seam already abstracts logical model names, model opening, input metadata/execution, placement and backend selection. NCNN graph mappings are centralized in `ffnn_ncnn.cpp`; native pipeline logic is in `ffpipe.cpp`. Avoid adding model-specific filenames and file resolution into Kotlin or pipeline callers.

## Principles and hard guardrails

- Keep the user-facing application, JNI surface and existing supported workflows intact.
- One model/stage change per experiment; no simultaneous detector + landmark + swapper changes.
- CPU path remains a valid fallback; Vulkan must be correctness-checked per device.
- Never infer handset performance from translated emulator throughput.
- No new model may be resident concurrently with the baseline set just to benchmark it; load/unload and measure peak memory.
- Benchmark input media must be consented and locally held; do not commit faces/media.
- Do not check in model weights unless the upstream terms and repository policy explicitly permit redistribution.
- Existing NCNN pin remains unchanged until a reproducible build and regression matrix justify an update.
- Mark results as measured, inferred, or unverified. No marketing claims from synthetic tensor smoke tests.

## Phases and exit gates

### Phase 0 — Baseline capture & build reproducibility (P0, first)
**Tasks**
- Record current main SHA, app version/versionCode, model manifest revision, NCNN commit, NDK/Gradle/JDK versions, build flags and APK SHA.
- Run Python regression suite, Gradle unit/test lifecycle, Debug/Release Kotlin compile, CPU-only arm64 APK build and host NCNN graph smoke test.
- Confirm current branch clean and inspect diff before every commit.
- Capture existing native init/load lifecycle and allocations for each model.

**Exit gate:** repeatable clean build and test report, no unexplained baseline failures. If environment lacks staged ncnn, stage it per `docs/BUILD_INSTRUCTIONS.md`; staging artifacts remain ignored.

### Phase 1 — Real-device memory & latency baseline (P0)
Target first: realme RMX5303, 6 GB class, Android 16 per supplied report. Also test one lower-memory class if available.
- Run cold-start, local still swap, 4-frame clip, live preview (short), hosted BFS and hosted-after-local-warmup separately.
- Record PSS/RSS high-water, Java/native heap, model-load wall time, per-stage time, total elapsed, thermal status, process survival and output identity/quality.
- Test `lowMemory=auto/on/off`, CPU-only first; GPU only after CPU baseline.
- Capture the low-memory incident reproducibly and confirm new process-exit diagnostics include memory measurements.
- Explicitly note that hosted BFS and local NCNN are different paths; test release of local native pipeline before hosted route.

**Exit gate:** complete comparable measurements with at least 3 repeat runs per mode; no unexplained kill in the designated stable profile. If the app is killed, preserve log and stop adding heavier model candidates.

### Phase 2 — Native pipeline lifecycle & memory budget (P0/P1)
- Map every `Pipeline::init`, stage open/close, `release`, JNI owner, and global/static reference; document ownership and thread constraints.
- Ensure pipeline teardown releases all NCNN nets, GPU/Vulkan resources, tensor/work buffers and cached image state before a mode/runtime switch.
- Make model loading staged and fail-fast with model-role-specific diagnostics; never keep partial initialization silently alive.
- Introduce allocation/peak instrumentation behind a debug/diagnostic flag; do not log image pixels, embeddings, or user media.
- Avoid parallel model initialization on constrained devices until measurements prove it helps.
- Review large intermediate allocations, image copies, per-frame buffers and cache retention; reuse only when ownership and thread safety are explicit.
- Add a deterministic release-before-hosted/workflow-transition invariant and tests around PipeGuard/session transitions.

**Exit gate:** repeat local→hosted and hosted→local workflows; no stale native pipeline, memory overlap reduced/measured, repeated sessions return close to idle baseline, no crashes.

### Phase 3 — Stage timing & benchmark harness (P1)
- Add structured stage timing for detector, landmark5→68, 2DFAN, ArcFace, swapper, enhancer, compositing and frame orchestration.
- Expose one diagnostic snapshot with backend, CPU/GPU policy, low-memory policy, resolved model tier, model files/readability, load duration, timings and error reason.
- Keep diagnostics opt-in and redact path details where they expose private storage; no media/identity tensor logging.
- Add benchmark command/intent or test harness using fixed local fixtures and output checksums/metrics.
- Warm-up and steady-state measurements must be separated; report median and p90, not only best run.

**Exit gate:** reproducible stage-level profiles and comparable baseline-vs-change reports.

### Phase 4 — Landmark replacement experiment (P1, isolated)
Candidate: PFLD. Current model contract is FAN heatmaps (2DFAN4 64×64×68 plus five-to-68 refinement). PFLD researched variant emits 98 (x,y) points.
- Establish mapping of 98→the exact 68-point topology only if licensed and geometrically defensible; do not truncate indices.
- Implement an experimental adapter behind a feature flag and model spec, not replacing production default.
- Validate coordinate normalization, crop/affine convention, rotation, face-size sensitivity and confidence semantics.
- Dataset: frontal, profile, glasses, occlusion, expression, lighting, diverse consenting subjects.
- Metrics: normalized mean error (NME), failure rate, affine stability, downstream ArcFace cosine, swap visual boundary, per-face latency and incremental peak RAM.
- Compare against existing FAN and require equal or better quality plus a measurable resource win.

**Exit gate:** signed-off accuracy and memory/latency report; otherwise discard candidate and retain FAN.

### Phase 5 — Detector replacement experiment (P1/P2, isolated)
Candidates: SCRFD and UltraFace.
- Adapter must deliver detector boxes, scores, coordinate scale, clipping/NMS and **five stable landmarks**, or explicitly compose a separately validated landmark5 estimator.
- SCRFD multi-output decoding must be mapped by output names/shapes with model-version fixtures; no positional assumptions without verified graph contract.
- UltraFace candidate must not claim landmark support until weights/outputs prove it.
- Test recall, false-positive rate, missed small/profile faces, NMS behavior, five-point error, detector-to-landmark crop stability, ArcFace embedding consistency, end-to-end latency and peak RSS.
- Compare CPU/NEON first; Vulkan correctness and device-specific agreement test afterward.

**Exit gate:** detector + five-point contract passes complete benchmark and integration tests; retain YOLOFace unless candidate has objective advantage.

### Phase 6 — NCNN/Vulkan runtime reliability (P1)
- Keep pinned NCNN commit initially.
- Maintain CPU reference output on fixed fixtures.
- GPU trust check must test realistic detector inputs and not accept a meaningless synthetic-only agreement as sufficient. Expand staged verification to the full critical model set where feasible, while accounting for one-time cost and memory.
- Test each supported vendor/driver family; auto mode falls back to CPU if output shape, finiteness, or detector agreement fails.
- GPU failure must not poison CPU handles or force a process restart; policy changes happen after pipeline release.
- Check Winograd/FP16 options per model and measure accuracy drift as well as memory.

**Exit gate:** per-device policy documented; CPU fallback always works; no silent incorrect detections/swaps on GPU.

### Phase 7 — Model manifest & downloader hardening (P1)
- One authoritative manifest with logical role, runtime/backend, tier, file pair, byte size, SHA-256, upstream URL/revision, license/terms, optionality and compatibility.
- Validate path traversal, duplicate flattened names, content length/range, SHA-256, interruption/resume, atomic publish and concurrent download exclusion.
- Preserve the verified resumable behavior and add malformed server/range regression fixtures.
- Model storage usage, available space, duplicate variants and cleanup must be explicit; never delete user-selected/exported files without confirmation.
- Weight-license/provenance ledger for every model asset.

**Exit gate:** clean-install, interrupted/resumed, corrupted, stale manifest, low-storage and concurrent download tests pass.

### Phase 8 — UX/availability and workflow regression (P1/P2)
- Unsupported NCNN processors (EDTalk, LivePortrait components, fan685) are clearly unavailable, not shown as a download path with empty model lists.
- Exercise still, multi-face, video, live camera, batch, cancellation, lifecycle/background, save/export and backend switching.
- Hosted BFS preflight must precede any upload; validate route contract and user consent, and keep local model resources released while hosted inference runs.
- Provide actionable failure states, not false success or silent fallback.

**Exit gate:** regression matrix passes on physical target; feature availability matches the manifest/backend.

### Phase 9 — Release hardening (P2)
- Android API/ABI/device matrix, permissions/privacy review, crash/OOM review, build reproducibility, signing and release notes.
- Review code and model licenses independently, including commercial and redistribution restrictions.
- Publish benchmark methodology and known limitations (CPU throughput, optional models, backend availability).
- Final clean build, regression suite, APK hash and test report.

**Exit gate:** release candidate is reproducible, legally reviewed and no known P0/P1 issue remains.

## Prioritized backlog (implementation order)

| ID | Priority | Deliverable | Acceptance |
|---|---|---|---|
| UPG-001 | P0 | Baseline build/test/device report | hashes + repeated metrics |
| UPG-002 | P0 | Pipeline ownership/release audit | explicit lifecycle diagram and leak/overlap tests |
| UPG-003 | P0 | Local→hosted release-before-upload regression | no overlapping local models; hosted still succeeds |
| UPG-004 | P1 | Stage timing + diagnostic snapshot | timings and backend/model state visible in debug report |
| UPG-005 | P1 | Low-memory A/B on RMX5303 | repeated PSS/RSS/time/thermal comparison |
| UPG-006 | P1 | PFLD adapter proof-of-concept | correct topology + NME benchmark, behind feature flag |
| UPG-007 | P1 | SCRFD adapter proof-of-concept | five-point contract + recall/NME/latency comparison |
| UPG-008 | P2 | UltraFace detector experiment | weights/license confirmed; detector contract + benchmark |
| UPG-009 | P1 | Model asset provenance ledger | each graph/weight pair has source/checksum/license status |
| UPG-010 | P2 | Release/device regression matrix | all supported flows verified on physical device |

## Benchmark protocol (mandatory for any candidate)

1. Freeze commit, model revisions, compiler flags, device/OS and thermal start state.
2. Warm one baseline and one candidate in alternating order to reduce thermal/order bias.
3. Run at least 3 repeats; report median and p90.
4. Use identical consented fixture media and same source/target selections.
5. Report: detector recall/false-positive, landmark NME, alignment failure, ArcFace source/output and target/output cosine, visual seam review, stage ms, full elapsed, peak PSS/RSS, memory after cleanup, thermal state and process survival.
6. Include CPU-only result. GPU is a separate result, never blended into the CPU headline.
7. A model is promoted only if quality is not materially worse and the claimed speed/memory advantage is repeatable. Otherwise it stays experimental or is removed.

## Risks / stop conditions

- **OOM on target:** pause new model integration; prioritize peak allocation/lifecycle.
- **Candidate has unclear weights license:** no weights download/repackaging or release integration.
- **GPU output mismatch:** auto mode returns to CPU and candidate GPU path remains disabled.
- **No real-device access:** documentation/tests can advance, but device validation remains explicitly open.
- **Backend API churn:** no changes to JNI public signatures without a compatibility shim and regression proof.
- **Source branch advances during commit:** expected-SHA update fails; re-fetch head and rebase tree logically, never force.

## Immediate next implementation slice

Start with **UPG-002/003 lifecycle audit and debug-only stage timing (UPG-004)**, not a model swap. The known C71 low-memory exit and emulator OOM evidence make memory/resource lifetime the highest-value, lowest-regression-risk direction. Keep timings diagnostic-only and compile-gated; first confirm whether existing pipeline reports already provide equivalent instrumentation to avoid duplication.

For dated implementation status and verification evidence, see [UPGRADE_PROGRESS.md](UPGRADE_PROGRESS.md).
