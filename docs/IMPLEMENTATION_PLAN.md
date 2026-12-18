# Potara Face Fission — Execution & Implementation Plan

**Repository:** https://github.com/samredwings/Potara_Face_Fission
**Branch policy:** `main` only; no feature branches; no force-push.
**Baseline commit:** `573bdcfe85084fa6fbcbe7de9ad27d61dd612cab` (2026-12-18).
**Current app baseline:** `0.9.50-mic-debug` / versionCode 128.
**Platform:** Android ARM64; Kotlin/Compose, JNI/C++, NCNN CPU/Vulkan and native Qualcomm QNN paths.
**Status:** Active execution plan. Phase 0 inspection is complete; Milestone 1 implementation is in progress. A checked box means verified in source or tests, not merely planned.

---

## 1. Product outcome

Make Potara a dependable Android face-processing application with predictable controls, explicit user intent, reliable job lifecycle, model compatibility, and measured mobile performance.

The next release must correct the workflow reported by the user:

1. Choose a target.
2. Detect and show all target faces without swapping.
3. Load required models into standby after face analysis.
4. Assign each detected person to a source or Keep Original.
5. Save and lock the assignment map.
6. Press **Swap Now** to begin processing.
7. Do not change saved assignments unless the user explicitly chooses **Edit Assignments**.

For video, **Cancel means hard stop**: stop feeding/processing frames, abort the current uncommitted segment, release codec/muxer/extractor/native resources, delete partial output, and mark the job cancelled. Do not silently turn Cancel into Pause, graceful completion, or a partial exported video.

## 2. Engineering rules

- Work on `main` only. Never create branches or force-push.
- Inspect current `main` before every implementation session; do not rely on stale local copies.
- Preserve the existing QNN/NCNN inference architecture. Do not add ONNX Runtime to Android without a separate measured architecture proposal.
- Keep HyperSwap as the stable default. AlphaFace is an optional experimental model until reference and device validation pass.
- Do not copy desktop Python processors into Android without a native model/pre/post-processing implementation.
- No automatic inference that changes the output after target selection. Analysis and swapping are separate operations.
- No source reassignment from a stale selected-person cursor. Person selection and assignment are separate user actions.
- Prefer cached target face embeddings from the initial analysis. Do not run detector/landmarker/recognizer again for every assignment if the cached identity is still valid.
- Every behavior change gets a failing regression test first, then implementation, then focused and full test runs.
- Do not commit model weights, user media, SDKs, credentials, or signing keys.
- Every phase updates this document and `docs/CHANGELOG.md` with evidence, commands, and remaining limitations.

## 3. Current verified findings

### 3.1 Face assignment and preview

Source inspection of `MainActivity.kt`, `PreviewEngine.kt`, `SwapScreen.kt`, and `ffpipe.cpp` found:

- `selectSwapPerson()` immediately applies the current source brush by calling `assignSwapPerson()`.
- `selectSwapSource()` can apply the newly selected source to the currently selected person. This is the unexpected reassignment when switching sources.
- `assignSwapPerson()` calls `NativePipe.assignFaceAt()`; native `Pipeline::setFaceSourceAt()` performs face analysis again to obtain the identity embedding. The existing target face analysis/thumbnail work is therefore not fully reused.
- `refreshSwapped()` both warms the native pipeline and invokes `previews.swap()`. The target autowarm effect can therefore perform a real swap before assignments are reviewed.
- Native assignment is identity-based and is restored after pipeline initialization. Preserve this identity matching and the source-list/pipeline ownership safeguards.
- Current still-image workflow has no explicit Swap Now action because the preview is treated as the finished result.

### 3.2 Video cancellation

- `VideoJobControl.requestCancel()` sets a flag.
- `VideoSwapper` currently reacts by signalling encoder EOS and draining/finalizing the current MP4, explicitly retaining already encoded frames.
- `VideoJobRunner` then deletes the partial segment when it sees the cancel flag. This does not stop codec work immediately; it can spend substantial time finalizing after Cancel.
- Hard stop must remain distinct from Pause. Pause is a safe segment checkpoint; Cancel aborts the active segment and does not commit it.

### 3.3 Runtime and upstream model

- Potara's Android inference path is native QNN/QAIRT and NCNN, not ONNX Runtime Android.
- FaceFusion 3.10 desktop ONNX Runtime 1.32.0 is not a drop-in runtime upgrade for Potara.
- AlphaFace 256 needs its own model-specific embedding/preprocessing/weight behavior and validated NCNN/QNN artifacts. It must not be loaded as if it were HyperSwap.
- Upstream desktop feature parity is not the release goal. Port features only when the model license, mobile model format, memory budget, native integration, and test oracle are established.

## 4. Release milestones

| Milestone | Priority | Scope | Exit condition |
|---|---:|---|---|
| M1 — Deterministic face assignment | P0 | Analysis-only target load, source/person draft assignment, save/lock, explicit Swap Now, cached identity reuse | No swap before explicit start; source switching never overwrites a person; saved map is stable and restored |
| M2 — Video hard stop | P0 | Abort codec segment, resource teardown, partial-file cleanup, terminal CANCELLED state | Cancel stops at next safe native return; no segment commit, no partial output, Pause/Resume still works |
| M3 — Device regression and UX | P0 | Build/install, still and video user-flow tests on realme RMX5303; UI labels and diagnostics | User confirms assignment/cancel behavior on physical device; no regression in image/video |
| M4 — AlphaFace experimental swapper | P1 | Model contract, reference parity, NCNN then QNN packaging, model manifest and selector | Verified reference parity and device quality/performance; HyperSwap remains fallback |
| M5 — FaceFusion feature audit/ports | P1/P2 | Expression restorer, masking, detector/landmarker options, other processors ranked by value/cost | Each accepted feature has a mobile model plan, license review, tests and device budget |
| M6 — Reliability backlog | P1 | Close remaining verified audit findings in `POTARA_AUDIT_FINAL.md` | P0/P1 findings fixed or explicitly accepted with rationale |
| M7 — Performance & release | P1 | Profile CPU, QNN, memory, thermal, video throughput; release packaging and docs | Reproducible build, device matrix, measured release limits |

M1 and M2 are the active implementation scope. Do not begin AlphaFace porting until M1–M3 are complete.

---

## 5. Milestone 1 — Deterministic face assignment

### UX contract

**Target preparation**
- Selecting a still or video target clears the previous result, prior target identity cache, and assignment lock.
- Detect faces once and render numbered face thumbnails/boxes.
- Model loading may happen after target detection; loading must not call the swapper.
- Show a clear state: Detecting faces → Faces ready / No faces found → Models ready.
- The target remains original until Swap Now.

**Assignment editing**
- Tapping a person only selects/highlights that person.
- Tapping a source changes the draft assignment for the selected person only when the user confirms the assignment action; changing the active source alone must never mutate a person's mapping.
- Prefer an explicit **Assign to selected person** action (or tap a source after a person selection with a clear selected-person confirmation); source switching without a selected person is only source selection.
- Provide **Keep Original** for a selected person.
- Display source badge on every person thumbnail and show unassigned state clearly.
- Provide Clear Assignments and Edit Assignments.
- No person selection cursor may implicitly apply a source after another source is chosen.

**Save and execute**
- Save Assignments validates that every detected face has an explicit assignment or Keep Original. If incomplete, show which people remain unassigned.
- Saving freezes the assignment snapshot for this target and persists it with the current source identities/revision.
- Source-list or target changes invalidate the saved lock and require review again.
- After saving, assignment controls are read-only. Only Edit Assignments unlocks them.
- Swap Now is disabled until target, required sources/models, and saved assignments are valid.
- Swap Now performs exactly one user-requested operation; a new assignment edit invalidates any previous rendered result.
- For ordinary still swaps, show the result and then Save/Share. Do not treat analysis preview as a completed swap.
- For video, Swap Now starts the durable video job and existing pause/checkpoint behavior remains available.

### Implementation work packages

| ID | Work | Likely files | Required proof |
|---|---|---|---|
| M1.1 | Introduce explicit assignment state machine: ANALYZING, READY_TO_ASSIGN, EDITING, SAVED, SWAPPING, COMPLETE, FAILED | New pure Kotlin state/helper; tests | Transition and invalidation tests |
| M1.2 | Separate pipeline warm-up/face analysis from swap execution | `MainActivity.kt`, `PreviewEngine.kt` | Selecting target never calls swap; analysis populates faces |
| M1.3 | Cache per-face identity embeddings from analysis and use them for assignment | `NativePipe.kt`, `ffjni.cpp`, `ffpipe.h/.cpp`, Kotlin bridge | Assignment does not re-run detector/landmarker/recognizer; identity mapping remains correct |
| M1.4 | Remove brush side effects from person/source selection | `MainActivity.kt`, `SwapScreen.kt` | Source change cannot mutate existing mapping |
| M1.5 | Add Save Assignments / Edit Assignments / Swap Now controls and states | `SwapScreen.kt`, strings, `MainActivity.kt` | Compose/