# Changelog

## 0.10.3 (versionCode 142) — 2027-01-02

- Fixed Swap per-person wrong_swap: changing the active source chip now changes only the source brush/cursor. It no longer triggers an implicit reassignment of the highlighted person, so completed face tags remain stable when browsing sources.
- Kept assignment mutation behind the explicit Assign selected action; the Live screen's existing select-person-then-change-source behavior is unchanged.
- Added regressions for source selection after a completed assignment, preserving Person 1's mapping while assigning Person 2, and ensuring the Swap source-click handler cannot call the assignment routine.
- Exact-commit Android CPU/JVM, NCNN CPU APK, and NCNN Vulkan APK workflows all passed on 2027-01-02 (see Testing Strategy). Realme RMX5303 device acceptance remains open; no handset validation or image-quality improvement is claimed.

## 0.10.2 (versionCode 141) — 2027-01-01

- Added a Maven Central mirror fallback for Gradle dependency resolution and longer, bounded 429 retries in CPU, Vulkan and signed-release workflows.
- Added the signed CPU release workflow's SemVer/versionCode bump gate.

## 0.10.1 (versionCode 140) — 2027-01-01

- Added an explicit `-PofflineOnly=true` build mode; CPU builds remain hybrid-online-capable by default.
- CPU-only APK builds default NCNN to CPU; hybrid CPU builds keep hosted BFS available unless explicitly built offline-only.
- Offline-only builds force loopback instead of LAN binding and hide hosted processing.
- Model downloads remain a separate first-use setup step; once the model files are downloaded and verified, local still/video/batch processing is designed to work without hosted services.
- Migrated Android namespace and install identity to `com.potara.facefission`; this is a new application identity and does not inherit private app data from `com.facefusion.mobile`.
- Added a 422 `Unprocessable Content` result from the local video API when no face is detected across the clip.

## 0.10.0 (versionCode 139) — 2027-01-01

- Medium fix release: per-person assignment mode now overrides the global Largest face only selector across swap, enhancement, lip-sync and face-edit passes.
- Changing the source chip while a person is highlighted now reassigns that selected person; the compact accessible X exits recognition mode.
- Added a CI-enforced MAJOR.MINOR.PATCH policy and a one-step versionCode increment check for every new APK build.
- Developer CPU APK identity: `0.10.0-dev-mic-debug`, versionCode `139`, package `com.facefusion.mobile.dev.debug`.
- Documentation and workflows now distinguish an isolated developer identity from the 0.9.56 update-compatible identity. The Vulkan workflow remains source-tested for its parallel-install policy; no Vulkan artifact is claimed from this documentation patch.

## 2027-01-01 — selected source reassignment and recognition skip

- Changing the source chip while a person is highlighted in Swap now reassigns only that person to the newly selected source. Choosing a source with no person highlighted still changes the brush for the next explicit Assign action.
- The active Assign per person row now has a compact, accessible X control to exit face recognition without continuing the assignment workflow.
- Added source-level regression tests. Android CI and realme RMX5303 validation are still required; no image-quality improvement is claimed by this UI/source-selection fix.

## 0.9.60 (versionCode 138) — 2026-12-31

- Fixed stale per-person face assignments: saved snapshots now include the exact detected target-face and source-face counts as well as both list revisions. A swap is rejected when either face count changes, even if a revision counter was not advanced.
- Added regression coverage proving that a target-face or source-face count change invalidates saved assignments.
- This is a new install-test identity; CPU and Vulkan APK CI plus on-device RMX5303 acceptance are required before handoff.

## 0.9.59 (versionCode 137) — 2026-12-31

- Bug reports now prefer the durable timestamped run log even while the Activity still has an in-memory log; added regression coverage for same-process report composition.
- Multi-face assignments may be saved with any subset of faces tagged; unassigned faces are explicitly marked SKIP and remain unchanged in still and video Swap modes. Live retains its legacy default-source behavior.
- Added the deterministic VideoJobAgent lifecycle: QUEUED → render/segment verify → DELIVERING → MediaStore verification → COMPLETED with a persisted gallery URI. Delivery failures preserve the private MP4 and expose Retry Save in Library > Jobs.
- Added a quality-acceptance protocol for identity consistency, background preservation, mask-edge quality and multi-face skip correctness. Model/weight defaults are not changed without representative before/source/after fixtures.
- Improved hosted BFS and local still-image swap diagnostics, including backend settings, face count, inference duration, errors and output dimensions.
- Strengthened the hosted BFS default prompt to preserve head scale, body proportions and scene objects, and added consent/result warnings that hosted BFS is generative full-image editing and may still change the scene.


## 0.9.58 (versionCode 136) — 2026-12-28

- Bumped the install-test identity from 0.9.57 / 135 to 0.9.58 / 136 for the encoder Image-lifecycle fix test APK.
- Developer CPU test APK resolves to versionName `0.9.58-dev-mic-debug`, versionCode `136`, application ID `com.facefusion.mobile.dev.debug`.
- The isolated package remains side-by-side installable; existing stable/debug app data is not replaced. CI build and package verification must pass before APK handoff.
- Physical RMX5303 long-video finalization, Pause/Resume, Cancel and recovery acceptance remains pending.


## 2026-12-27 — isolated CPU device APK built and verified

- Exact source commit: `c9c925d57bd88603d859ee45b192f96ef588edec`.
- GitHub Actions: CPU/JVM run `52004137112`, CPU APK run `52004137113`, and Vulkan APK run `52004137107` all completed successfully.
- CPU device-test artifact: `potara-face-fission-ncnn-cpu-arm64-parallel-device-debug` (artifact ID `17933822754`, ZIP SHA-256 `4db51da8b549342f6909e9251f757764540fec958df23bd1f4b4db33f900cff9`).
- Embedded APK: `potara-face-fission-0.9.57-dev-debug.apk`; application ID `com.facefusion.mobile.dev.debug`; version `0.9.57-dev-mic-debug` / versionCode `135`; APK SHA-256 `7457bf0b808df1006fea0c2f75d5695990b9faf80fbf33736b38abf495df73cf`.
- Backend configuration verified from CI build metadata and APK inspection: NCNN upstream `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`, ARM64, OpenMP ON, Vulkan OFF, QNN OFF. The workflow verified the actual APK application ID before upload.
- Physical RMX5303 acceptance has **not** been run; this artifact is a candidate for the device test, not evidence that video finalization is fixed on hardware.

## 2026-12-27 — automatic isolated CPU device build

- Changed the main-push CPU APK workflow to use `com.facefusion.mobile.dev.debug` automatically, while retaining the manual `parallel_install=false` opt-out. The application ID is verified before the APK artifact is uploaded.
- Expanded build-identity regression coverage to assert the push-triggered isolated package and matching artifact name.
- Updated the RMX5303 device-acceptance runbook and testing strategy so they point to the automatic artifact rather than requiring a manual workflow dispatch.


## 2026-12-27 — safe parallel-install test workflow

- Added an optional `parallel_install` input to the manual NCNN CPU debug workflow, enabled by default for manual runs. It applies the existing explicit `-PdevBuild=true` Gradle identity and produces package `com.facefusion.mobile.dev.debug`, allowing the test build to coexist with the existing `com.facefusion.mobile.debug` install.
- The workflow verifies the expected APK application ID before upload and records the application ID and parallel-install setting in `build-info.txt`. Push-triggered builds now default to the isolated developer identity; a manual dispatch can explicitly opt out.
- Added Python source regressions for the manual workflow default, Gradle developer identity flag, package verification and isolated artifact name.
- Added `docs/DEVICE_ACCEPTANCE.md` and linked it from the implementation plan and testing strategy. Physical RMX5303 video finalization, Pause/Resume, hard Cancel and recovery remain open; CI does not substitute for handset acceptance.


## Unreleased

- Fixed the shared video/live encoder feed to close each writable MediaCodec input Image immediately after plane conversion and before queuing its input buffer. This prevents retained Image wrappers/direct plane buffers from exhausting or stalling a codec's finite input-buffer pool.
- Added focused regression tests for close-before-queue ordering, cleanup when plane conversion throws, and the ByteBuffer fallback when an input Image is unavailable.


## 0.9.57 (versionCode 135) — 2026-12-26

- Added an explicit acknowledgement before on-device processing of identifiable people's likenesses across still/video/portrait/batch swaps, Live, API processing routes, and the ADB headless self-test. The headless action intent is consumed before showing the dialog so an Activity recreation cannot replay a processing request.
- Added matching Russian, Simplified Chinese and Traditional Chinese consent text. The BFS online notice remains separate because it uploads selected images to a third-party service.
- Added a pinned schema-v2 model inventory with explicit QNN/NCNN backend and tier variants, strict provenance/path/hash validation, an immutable manifest URL, and weight downloads pinned to the exact upstream model revision. Older APKs retain their legacy manifest endpoint.
- Expanded P0 regression coverage for API image decode limits, unique/admitted video uploads, native exception handling, JNI array bounds, manifest policy, consent routing, locale resources and headless self-test handling.
- Added a manual, secret-backed signed NCNN CPU release workflow. It requires explicit distribution-rights confirmation and signature verification; it does not auto-publish.
- This is an install-test identity, not distribution approval. Physical realme C71 acceptance, model redistribution/licence review, and signing-secret setup remain open.

## 0.9.56 (versionCode 134) — 2026-12-19

- Fixed the bottom floating Swap button bypassing the saved face-assignment requirement. It now remains disabled until the assignment snapshot is saved, matching the primary Swap button; the existing start-handler validation remains as defence in depth.
- Added a Python source regression that checks the primary and floating Swap button guards independently. The regression failed on the floating button before the fix and passes after it.
- Source and unit-level verification only; physical realme device acceptance is still required before distribution.

## 0.9.55 (versionCode 133) — 2026-12-19

- Rebuilt test_potara_branding.py from the complete clean baseline after earlier automated replacements left duplicate trailing content in the file. The versionCode check is dynamic, the versionName/variantTag declaration is checked, and the existing archivesBaseName naming assertion is preserved.
- Bumped the install-test identity to 0.9.55 / versionCode 133. Earlier 0.9.51–0.9.54 artifacts are not approved for handoff; only this exact commit will be tested on Android 15 before distribution.

## 0.9.54 (versionCode 132) — 2026-12-19

- Completed the branding test repair: the versionCode assertion is now version-agnostic, a versionName/variantTag declaration check is retained, and the existing archivesBaseName naming assertion is preserved as a separate assertion.
- Bumped the install-test build to 0.9.54 / versionCode 132. Earlier 0.9.51–0.9.53 artifacts are not approved for handoff; only the exact 0.9.54 CI artifacts will be emulator-tested and considered.

## 0.9.53 (versionCode 131) — 2026-12-19

- Fixed the malformed branding-test edit from the 0.9.52 commit. The Python assertion had become one unterminated line, so CI failed during test-module import; no 0.9.52 APK is approved for distribution.
- The test now validates a positive Gradle versionCode without asserting a specific historical number, and retains the archive-name assertion separately. Locally verified: 204/204 Python regressions pass.
- Bumped the next install-test identity to 0.9.53 / versionCode 131. CI and Android 15 emulator installation/launch checks are required before handing out the APK.

## 0.9.52 (versionCode 130) — 2026-12-19

- Corrected the branding regression test: it had hard-coded versionCode 128, so the routine 0.9.51 / 129 bump failed the Python CI suite. The test now validates that versionCode and versionName are declared without pinning one historical build number, preventing this recurring failure on future bumps.
- Bumped the next install-test build to 0.9.52 / versionCode 130. The 0.9.51 artifact is not an accepted handoff build because its CPU/JVM workflow failed this stale test; do not distribute it.
- No inference/video behavior changed beyond the encoder EOS fix already recorded below. Emulator install/launch smoke testing is required before the APK handoff.

## 0.9.51 (versionCode 129) — 2026-12-19

- Version-only follow-up to the encoder EOS submission fix on `main`: the previous APK artifacts were incorrectly published as `0.9.50` / versionCode 128 even though their source included a new code change. This build assigns the fix its own install identity, `0.9.51` / versionCode 129.
- The encoder EOS retry/drain behavior and four focused regression tests are unchanged from the preceding source fix. CPU and Vulkan APKs must be rebuilt from this versioned commit; this entry does not claim device-level MediaCodec acceptance.

## 2026-12-19 — retry encoder EOS input submission before MP4 finalization

- Fixed the reported `video encoder did not finish finalizing within 60 seconds` path. `VideoSwapper.signalEncoderEOS()` previously attempted `dequeueInputBuffer(100_000)` once and silently skipped queuing `BUFFER_FLAG_END_OF_STREAM` when no input slot was immediately free. The finalizer could then wait for output EOS that had never been requested.
- Replaced the one-shot call with `VideoEncoderEosSubmitter`: retry input acquisition, drain pending encoder output between attempts to free codec capacity, observe cancellation, emit progress diagnostics every five seconds and fail clearly if input EOS cannot be queued within 15 seconds. The separate 60-second output-EOS finalization guard remains.
- Added four focused tests for retry/drain ordering, cancellation while waiting, bounded timeout and exactly-once EOS submission.
- Local verification: Python 204/204; Kotlin/Robolectric 125/125 across 29 suites; `:app:lintDebug` BUILD SUCCESSFUL (0 errors, 90 warnings, 41 informational); `:app:compileReleaseKotlin` BUILD SUCCESSFUL; `git diff --check` clean. Exact-commit GitHub CI/APK and realme hardware acceptance remain pending.

## 2026-12-19 — centralized M1 face-assignment session

- Added a single `FaceAssignmentSession` Compose snapshot to own Swap assignment mode, phase (`DISABLED`, `EDITING`, `ASSIGNING`), draft mappings, save lock, per-person identity vectors and the frozen-snapshot identity cache. `MainActivity` now routes person/source selection, assign, save, edit, clear, enable/disable and async assignment completion through pure session transitions.
- Made the native identity assignment window exclusive: a second assignment, person selection or clear cannot mutate the session while native assignment is in flight. Completion commits the mapping and a defensive copy of the 512-float identity together; failures leave the draft uncommitted and release the phase in `finally`.
- Save now requires one finite 512-float identity for every person mapping, preventing a saved/locked assignment set that cannot be replayed into a fresh native pipeline. Moving the active source cursor does not unlock saved assignments; changing the target/source revision still invalidates the snapshot.
- Added focused session-policy tests for lifecycle, independent selection, exclusive assignment, identity integrity, save/edit locking, clear/disable and cursor behavior.
- Local verification after implementation: Python 204/204; Kotlin/Robolectric 121/121 across 28 suites; `:app:lintDebug` BUILD SUCCESSFUL (0 errors, 90 warnings, 41 informational); `:app:compileReleaseKotlin` BUILD SUCCESSFUL; `git diff --check` clean. GitHub CI then passed Android CPU/JVM checks, ARM64 native stub compilation, NCNN CPU APK build/backend verification and NCNN Vulkan APK build/backend verification for commit `582482d`.
- Downloaded and verified both exact-commit debug APKs. CPU (Vulkan OFF, OpenMP ON, QNN OFF) SHA-256: `0ac6a6d1e1ac1b80dcb62c12c6ffc0659f78b79893f7e7f125289d1545aeddfb`. Vulkan (Vulkan/SimpleVK ON, OpenMP ON, QNN OFF) SHA-256: `414d5c4c161e90d75f495035425a5ba32713af90c64f487c720fba362b2c2034`. Embedded build-info identifies commit `582482d`; APK ZIP integrity and ARM64 native libraries were checked. Physical realme still/video acceptance remains pending.

## 2026-12-19 — hosted token scope, release-key seam, API service type and audit cleanup

- Fixed F-08: a saved Hugging Face bearer token is now attached only to the exact `huggingface.co` Hub metadata origin. The public `hugging-apps-bfs-best-face-swap.hf.space` host and lookalikes receive no token, including the result-download connection. Added host-policy tests and updated source-contract checks.
- Fixed F-17: removed the mutable `keyProviderForTests` hook from production `HfTokenStore`. Production storage always gets its key from Android Keystore; AES-GCM pack/unpack is a shared codec tested with an explicit software key, including tamper rejection.
- Fixed F-22: removed the unreferenced inert `ContentGate` Kotlin compatibility object and its test, including its empty message APIs. The separate native no-classifier compatibility ABI remains gated off by the default NaN threshold and is not a content-safety control.
- Fixed F-27: the persistent, explicitly user-enabled local API listener is no longer misdeclared as Android 15 `dataSync` work. `ApiService` now declares `specialUse` plus its service-level subtype and permission. Google Play distribution requires the matching foreground-service use-case declaration/review.
- Improved F-09 consent copy in English, Russian and Chinese to identify the exact third-party Space hostname and clarify that cancelling the app request may not stop its hosted GPU job.
- Added `FaceAssignmentDraftPolicy` to keep person selection, source selection and explicit assignment as separate pure transitions. Five tests prove selection does not mutate mappings, explicit assignment changes only one person, Keep Original is explicit, and invalid indices are rejected. MainActivity now applies these tested transitions.
- Final local verification: Python 204/204; Kotlin/Robolectric 110/110 across 27 classes; `:app:lintDebug` BUILD SUCCESSFUL (0 errors, 90 warnings, 41 informational); `:app:compileReleaseKotlin` BUILD SUCCESSFUL; `git diff --check` clean. The current patch still needs its own GitHub CI/APK workflows and realme device validation.

## 2026-12-19 — video cancellation commit-boundary guard

- Closed a cancellation race in `VideoJobRunner`: a user cancel arriving while an active segment is being synced/inspected, renamed or hashed is now rechecked before the segment is added to the durable manifest. If cancellation wins before that commit boundary, the candidate artifact is deleted and the job is recorded as cancelled (or recoverable on service timeout).
- Added `VideoJobCancellationTest` for both branches: cancelled artifacts are discarded; non-cancelled artifacts remain available for commit. Existing `VideoJobControlTest` and `MediaResourceScopeTest` continue to cover pause/cancel separation and reverse-order codec/muxer/extractor cleanup.
- Physical hardware codec cancellation is still unverified; this is a source/unit regression, not a realme device test.
- The parent `feef71d` GitHub Actions tests/lint, CPU ARM64 APK and Vulkan ARM64 APK jobs all completed successfully. Their APKs are from `feef71d` and do not include this later cancellation-boundary patch.

## 2026-12-19 — execution plan refresh and M1/M2 verification status

- Replaced the truncated 10 KB implementation-plan draft with a complete active plan tied to current `main` (`feef71d`). It distinguishes verified source behavior, unit-test coverage, pending GitHub CI and physical-device acceptance.
- Reclassified the face assignment workflow from source inspection: analysis-only target preparation, explicit person/source assignment, Keep Original, revision-bound Save/Lock, Edit Assignments, Swap Now and cached per-snapshot identities are present. The single centralized enum state machine and handset acceptance remain open.
- Recorded the existing video hard-stop path and its boundary: cancellation aborts the active uncommitted segment and cleans temporary/final output; previously committed checkpoints are intentionally retained until the user removes the cancelled job. Hardware MediaCodec cancellation remains unverified on the target phone.
- Marked `DEVELOPMENT_ROADMAP.md` as historical context and pointed it to the active plan so its older status/commit references are not mistaken for current main. No runtime behavior changed in this documentation-only update.

## 2026-12-19 — API video admission and per-address rate limiting

- Closed audit finding F-12: `/swap_video` now acquires a non-waiting, process-local admission permit after headers/authentication and before reading the body. A competing upload receives HTTP 503 immediately and cannot occupy the second HTTP worker; the permit is transferred to the request and released from route cleanup, or from the parser's `finally` on partial upload/storage errors.
- Added a bounded per-address token bucket (20-request burst, 2 requests/second refill, 256 tracked addresses with idle expiry). Excess connections receive HTTP 429; the accept loop still dispatches accepted health requests to the worker pool rather than running route logic on the accept thread.
- Added Robolectric coverage proving a slow first upload cannot starve `/health`, a second slow upload is rejected before staging, sequential uploads still use distinct temp files and clean up, plus deterministic token-bucket burst/refill/address-bound tests.
- Verification: 100/100 Kotlin/Robolectric tests across 25 classes; 203/203 Python regressions; `:app:lintDebug` and `:app:compileReleaseKotlin` both BUILD SUCCESSFUL. Lint reported 0 errors, 90 warnings and 41 informational items. No physical-device API stress test is claimed.

## Unreleased

- Implemented the F-15 code path: added a schema-v2 model manifest with explicit QNN/NCNN backend and tier pairs, generated from the earlier HF snapshot whose digest matched the existing APK pin. The v2 inventory is hosted in this repository; model weights remain on the configured Hugging Face source/mirror, and legacy app builds retain their original manifest endpoint.
- Bound backend and tier-chain resolution under PipeGuard for both inventory refresh and downloads. The service now passes the explicit backend to a strict schema/provenance/path/hash validator; tests cover backend-tier mismatch, fallback selection, duplicate variants/files, invalid paths and legacy schema rejection. CI is still required before this item is considered verified.

- Added a realme RMX5303 / Android 16 field report for app 0.9.56 (versionCode 134), generated 2026-12-22. The visible run excerpt reports the same 60-second encoder-output finalization timeout. It shows NCNN reporting “Vulkan checked against the CPU”, but this line alone does not prove every model ran on Vulkan.
- The visible stage averages total approximately 8.72 s/frame (detector 0.565 s, landmark 2.627 s, recognition 0.788 s, swap 4.126 s, enhancement 0.549 s, geometry 0.064 s), implying roughly 54.7 minutes for 376 frames if sustained. This is an estimate from the excerpt, not a measured complete-run duration. Visible PSS is about 0.94–1.05 GB and available RAM about 1.27–1.64 GB; the excerpt does not show an OOM event.
- Important distinction: main already contains the 2026-12-19 encoder-input-EOS retry/drain fix (VideoEncoderEosSubmitter, 15-second input-EOS submission bound) plus a separate 60-second wait for output EOS. The field report excerpt stops at frame 13/376 and omits the EOS/finalization diagnostics, so it does not establish whether the input-EOS retry path ran or whether the codec failed to emit output EOS after input EOS was queued.
- Next diagnostic gate: retrieve the complete persisted run log and verify the APK's embedded source commit. Preserve the lines from “decoder reached end-of-stream” through the final timeout, including “encoder end-of-stream input queued” or the 15-second input-EOS error. Do not increase the 60-second timeout or change encoder behavior until those paths are distinguished. Physical RMX5303 acceptance remains open.


- Added a repeatable Android device benchmark capture script and A/B protocol for fixed
  detector-every-frame versus bounded adaptive tracking. It captures app/native timing,
  process CPU, PSS, thermal service and battery telemetry; no physical-device results or
  speedup are claimed until the RMX5303 run is completed.

## 2026-12-16 — Part 3 Library and launcher integration

- Added a Library destination with Images, Videos, Saved Faces and Jobs sections. Images and Videos query the app's own MediaStore folders, support opening in the app, sharing and deletion, and display the persisted storage location. Saved Faces reuses the existing saved-face state and picker callbacks rather than migrating or duplicating its records. Jobs reads Part 2's durable `VideoJobStore` manifests and exposes the existing pause, resume, cancel, open and remove actions.
- Added the supplied Potara Emerald launcher artwork as an Android mipmap resource, with Classic and Emerald launcher aliases. The MainActivity no longer has a separate launcher filter; the default alias is enabled and the Emerald alias is disabled at install. The Settings selector enables the requested alias before disabling the other.
- Removed the Buy Me a Coffee and unrelated-project promotional block from Settings > About. Kept author attribution, project and upstream links, copyright and licence notice.
- Preserved the existing `ModelPaths` and native runtime checks for optional processor models; the proposed Agent 3 filename-pattern gate was not integrated because it did not match the app's actual model inventory/backend paths.
- Remaining gaps are recorded in [AGENT_3_HANDOFF_REPORT.md](AGENT_3_HANDOFF_REPORT.md): batch queue jobs are not yet shown in the unified Jobs list; physical-device icon switching/upgrade tests, full backend feature-gating QA, the device QA matrix, new performance/thermal measurements, fresh model-license audit and signed release build remain open.
- CI for the current Part 3 source is running; no APK or release success is claimed until those workflows complete. Existing emulator performance figures remain historical and are not new Part 3 measurements.

## 2026-12-12 — audit remediation and hosted BFS parity

- Fixed I420/YUV native bounds: packed I420 now rejects odd/oversized 4:2:0 frames before allocation; direct Y/U/V and encoder planes validate stride/capacity before access; all BGR JNI entry points and resize destinations enforce the 64-million-pixel/JNI byte budget. Live camera recordings crop incomplete odd edges, and ordinary video/photo-video encoder dimensions are aligned to both the hardware capability and an even 4:2:0 boundary.
- Scoped VideoSwapper decoder, encoder, muxer and extractors to reverse-order stop/release cleanup on every exit. Muxer finalisation must succeed before the output is kept, and the video tracking-period override is reset in `finally`. AudioDecoder now caps lip-sync PCM at 32 MiB / 180 seconds and releases a partially configured codec on every path.
- Validated detector, landmark, recognition, swapper, lip-sync, enhancer and optional model outputs before any native tensor indexing/copy.
- Bounded API request workers to two threads plus eight queued connections, gave HTTP headers a 10-second absolute deadline (408 on timeout), and added prompt Android 15 `dataSync` foreground-service timeout cancellation/teardown for API, downloads and batch work.
- Pinned the model manifest itself to APK-reviewed SHA-256 `58bb02590be77a7f1ba6776674bf9e7c3d2d4d2a90441d44fea9a22138d757d9`; individual model files continue to be size/hash checked before commit. Download cancellation now disconnects the active socket while preserving resumable `.part` data.
- Matched the official Hugging Face BFS Space contract: both Turbo and Base modes; 1K/1.5K/2K; mode-specific steps (Turbo 6 default, Base 30 default); BFS LoRA strength; seed/randomize; prompt. The selected Space mode, scheduler/adapter stack and 2K GPU route execute on the Space itself, so no duplicate model weights are bundled in the APK. Both oriented images are uploaded losslessly as PNG (up to 64 MiB each), Gradio response images are decoded under a 16 MP/8192-edge limit, and the actual seed used is shown in the result status. A personal HF token is sent only to Hub revision metadata, not to the public Space inference endpoints.
- Release now enables R8/resource shrinking and emits a separate full native symbol archive rather than retaining `.so` debug symbols in the APK. Refreshed architecture, API and test documentation.
- Added native host and JVM regressions. Verification: **154/154 Python regressions**, **68/68 Kotlin/Robolectric tests**, **0 Android lint errors (73 existing warnings)**, Release Kotlin compile, R8 minification/resource shrinking, Android ARM64 NDK JNI/pipeline compile-only CMake build, and host I420/plane-bound tests all passed. The model-manifest digest was rechecked against the live published manifest; the BFS Space SHA remained the pinned `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`.
- Not claimed: a full Debug/Release APK or backend-enabled inference was not built in this environment because the ignored staged Android NCNN archive and proprietary Qualcomm QAIRT/QNN SDK are not present. No physical realme C71, QNN/HTP or thermal/quality benchmark was available; those still require handset validation.

## CPU optimization progress (2026-12-09)

- Confirmed the published six-pair NCNN model set is already FP16 storage: a real conversion with the pinned \`ncnnoptimize\` tool left the aggregate \`.bin\` weight bytes unchanged (603,903,564 bytes). The exporter now rejects parameter-only size reductions and reports weight-only byte totals.
- Evaluated a read-only mmap weight loader against the path-based loader using the same host NCNN build, model files and aligned input tensors. All five graphs passed, but mapped loading raised peak host RSS from 1,442,852 kB to 1,833,148 kB (+390,296 kB, 27.1%). The production mmap change and its experimental tests were removed; the existing path-based loader remains.
- Updated the host model smoke harness to allocate input tensors with NCNN's aligned Mat allocator. Detector, landmark, recogniser, Hyperswap 1a and optional GPEN all returned finite output tensors.
- Added cached ArcFace embedding reuse for confident single-face tracked frames when the swapper weight is the default 0.5 (zero target-identity blend). It is disabled when identity-based selection is active, when landmarks are not confident, and for non-default swapper weights; the cache refreshes on real detections and is invalidated with the tracker. Six focused regressions cover the gate and lifecycle.
- Validation is host-side only. No Android target-device PSS, sustained FPS, thermal or identity-quality improvement is claimed; realme C71 on-device validation remains required. No model binaries or converted model weights were committed.

## 0.9.45 (versionCode 123)

- Large video inputs on the NCNN CPU backend now default to a 1080p short edge before face detection and swapping, reducing CPU-side frame work and peak frame-buffer size on non-NPU devices. Qualcomm/QNN keeps source resolution; clips at or below 1080p keep their source dimensions on either backend.
- NCNN automatic low-memory mode now covers devices reporting less than 8 GiB of RAM, including nominal 8 GB phones whose Android-reported total is around 7.5 GiB. The mode limits CPU workers and disables Winograd to trade speed for memory headroom.
- Video run logs now record the effective output cap, FPS, tracking interval, low-memory selection and an entry marker immediately before the first native frame inference. This distinguishes decoder/initialization delays from a long first CPU inference.
- Added regression tests for the large-video resolution default and the 8 GB-class NCNN low-memory threshold.

- Fixed model export to shared storage: the Android folder picker returns a tree URI, while `DocumentsContract.createDocument()` requires the selected folder's document URI. Export now converts the URI before creating model files.
- Export lists the destination once, avoids overwriting existing model backups, detects same-name size conflicts, verifies the copied byte count, and deletes a newly created partial destination after a failed copy so it can be retried.
- Export feedback now includes copied bytes and the first concrete failure reason, including folder-provider access errors. Settings explains that app storage is the live inference location and shared export is a portable backup that can be restored with verified import.
- Added Robolectric coverage for converting SAF tree URIs into parent document URIs and rejecting non-tree URIs, plus Python regressions for parent URI use, partial-file cleanup and useful export reporting.
- Validation: 111/111 Python regressions, 48/48 Kotlin/Robolectric tests on the committed-main source set, and the ARM64 CPU-only Debug APK build passed. Two unrelated untracked API/PipeGuard test files in the shared worktree were kept out of this release.

## 0.9.44 (versionCode 122)

- Added an explicit Fast mobile preset for local video swaps: native 256px pixel boost, maximum 720p and 15 fps (without raising any user-selected lower cap), face re-detection every four frames, and face enhancement off. The preset is opt-in and does not change still-image processing or alter settings until selected.
- Single-video swaps now request cancellation whenever the Activity leaves the foreground. The in-flight native frame is allowed to finish, then VideoSwapper finalises the already-encoded partial MP4 instead of continuing in the background.
- Wrapped native pipeline teardown and `PipeGuard` release in `finally` so Activity cancellation cannot leave the shared pipeline locked.
- Persisted a bounded 48 KiB run log, with frame count, elapsed time, average FPS, ETA, existing native stage timings, and process PSS/available-memory snapshots every five seconds of progress. Bug reports recover this log after Activity/process recreation.
- Validation: 87/87 Python regressions, 23/23 Kotlin/Robolectric tests, and CPU-only ARM64 Debug APK build passed. No measured realme C71 speedup, memory reduction, output-quality improvement, or full on-device inference is claimed; the physical phone still needs an A/B run with the supplied clip.

## 0.9.43 (versionCode 121)

- Fixed native graph ownership so all ten graph handles are released on pipeline destruction and reinitialization.
- Serialized access to the process-global native pipeline across preview, live camera, video playback, runtime settings, device probes, and self-test.
- Made preview/live/player startup and cancellation release ownership safely; video shutdown now drains the frame pump before native resources are released.
- Hardened Activity destruction and preview invalidation so one feature cannot free native resources owned by another.
- Validation: 82/82 Python regressions, 18/18 Kotlin/Robolectric tests, CPU-only ARM64 Debug APK build, and Android 15 emulator install/launch passed. No physical realme C71 benchmark, QNN/HTP validation, or full model inference is claimed.

## 0.9.42 (versionCode 120)

- Added verified model import and shared-storage export.

## 0.9.41-mic-debug (versionCode 119)

- Renamed the Android app's user-facing identity to **Potara Face Fission** across launcher labels, in-app wordmark, API page and notification, bug reports, localized save labels, saved-media folders, and debug APK filename.
- Kept the Android application ID and upstream FaceFusion attribution unchanged for install compatibility and accurate source credit. The launcher artwork is unchanged in this name-only update.

## 0.9.41-mic-debug (versionCode 118)

- Added an optional personal Hugging Face access token for hosted BFS Spaces. The token is encrypted at rest with Android Keystore, masked in Settings, and sent as a Bearer token only to the pinned Hugging Face Hub/Space HTTPS hosts.
- Added save/remove controls and translated the HF access settings into Russian and Simplified/Traditional Chinese. Public Space access remains usable without a personal token.

## 0.9.41-mic-debug (versionCode 117)

- Added a Live-screen gallery-video shortcut that opens the existing full-resolution per-frame video face-swap workflow.
- Hosted BFS photo upload now reports byte-based progress for both selected photos instead of showing a static uploading label.

# Changelog

## 2026-12-19 — per-snapshot face identity cache

- Added a JNI full-analysis API that returns each detected face's box and normalized 512-float identity in one pass.
- The Swap assignment row remains detector-only during preview. On the first assignment for a frozen snapshot, Kotlin builds a one-to-one IoU mapping from analysed faces to displayed people and caches valid identities; later assignment taps reuse the cached identity rather than repeating detector, landmark and recognizer inference.
- Cache invalidation follows snapshot recapture, clear and target reset. Existing source-list revision, native slot-count, and `PipeGuard` protections remain in place.
- Added Kotlin tests for detector-order independence, malformed/unmatched rows, non-finite identities and one-to-one matching.
- Validation: Python regression and Kotlin/Robolectric tests passed; Android ARM64 native compile-only build passed. Device-level latency and identity-order validation remain pending; the first assignment still performs one full analysis per frozen snapshot.


## 2026-12-19 — adaptive CPU face tracking

- Added an opt-in adaptive detector cadence for the existing single-face video tracker. High-confidence, low-motion tracks may use up to eight frames between YOLO detections; moderate motion/confidence reduces the interval to at most two; low confidence, large motion, or malformed landmark coordinates force the next-frame detector pass.
- The user's configured tracking interval remains a hard upper bound. A zero interval remains disabled, and multi-face/reference/assignment/lip-reference paths continue to force fresh detections. 2DFAN4 still runs every frame; only detector and full-frame letterbox work is skipped.
- Added a standalone C++ policy test covering interval bounds, confidence/motion thresholds, normalized landmark displacement, and non-finite input fail-safe behavior.
- Validation: **199/199 Python regressions**, **93/93 Kotlin/Robolectric tests**, **Android lint 0 errors (90 warnings)**, and Android ARM64 CMake compile-only build passed. The adaptive policy and tracked-embedding focused tests passed. No Android device FPS, memory, thermal, or identity-quality improvement is claimed; thresholds remain experimental and the default zero-track-period path is unchanged. No Android device FPS, memory, thermal, or identity-quality improvement is claimed; thresholds remain experimental and the default zero-track-period path is unchanged.


## 2026-12-12

- Updated NCNN CPU scheduling to use NCNN's Android big-core affinity mask and detected big-core count, applying the non-thread-safe affinity switch once and retaining the bounded two-worker low-memory / four-worker normal caps. Existing FP16 packed/storage/arithmetic options and the existing `-O3` / static OpenMP native build remain unchanged.
- Reduced the preview bitmap long-edge cap from 1920 px to 1280 px. The exact-frame BGR-to-ARGB conversion applies the cap while converting, limiting preview bitmap memory and downstream image-copy work to a 720p-class viewport without changing the full-resolution export pipeline.
- Replaced separate target/result preview panes with one draggable before/after comparison surface. Both frames share one zoom transform; face and lip-reference overlays, face picking, target capture/change/remove, model download, progress, and save-preview actions remain available.
- Added regression coverage for big-core CPU policy, preview scaling, and the unified comparison surface. Verification: 134/134 Python regressions; `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:compileReleaseKotlin` passed with QNN staging skipped because the proprietary QAIRT SDK is not available in this environment. The pinned NCNN revision built for Android ARM64 CPU/OpenMP, and the actual `FF_NCNN=ON` Potara native CMake target compiled and linked successfully. No physical-device performance benchmark or face-output quality test is claimed.

## 2026-12-08

- Closed audit finding F-03: all 65 NativePipe JNI exports now execute behind a non-throwing native exception boundary. std::bad_alloc, standard exceptions, and unknown C++ exceptions are converted to a per-entrypoint lastError() diagnostic and the method's established failure result; no C++ exception can unwind through JNIEXPORT.
- Checked and cleared pending Java exceptions immediately after all 28 Get*ArrayRegion reads, including the shared options and face-editor copies. JNI string acquisition now clears allocation exceptions and releases acquired UTF chars during C++ unwinding.
- Added a host-compiled C++ regression for success, allocation failure, standard/unknown exceptions, return fallbacks, and void methods, plus source checks that every export and array-region read is guarded.
- Verification: 91/91 Python regressions; ./gradlew :app:testDebugUnitTest -PcpuOnly=true --no-daemon (BUILD SUCCESSFUL); ./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon (BUILD SUCCESSFUL, ARM64 native CMake build). The CPU-only build skips QNN staging. No physical-device OOM/fault-injection test was run.
- Closed audit finding F-04: the nine frame/source JNI entrypoints now validate positive dimensions and exact input-array lengths before allocating image buffers or copying data. portraitFrame validates both the still/output frame and optional driver frame. GetArrayLength exceptions are cleared and reported through lastError(); BGR byte-count validation rejects sizes that cannot fit a JNI jsize.
- Added host-compiled boundary tests for safe BGR byte counts and source regressions proving each audited JNI entrypoint checks its array before allocation/copy. Verification: 93/93 Python regressions, Kotlin/Robolectric BUILD SUCCESSFUL, and :app:assembleDebug -PcpuOnly=true --no-daemon (BUILD SUCCESSFUL, ARM64 native CMake build). QNN staging is skipped in CPU-only mode; no physical-device fault injection was run.
- Closed audit finding F-05: argbToBgr and bgrToArgb now validate positive dimensions and compute the pixel product in int64_t, rejecting inputs above 64 Mi pixels before array access or allocation. bgrToArgb also validates its requested output pixel count before allocating the downsample buffer. Added exact-limit, over-limit, and extreme-dimension host-native regression cases. Verification: 95/95 Python regressions, Kotlin/Robolectric BUILD SUCCESSFUL, and :app:assembleDebug -PcpuOnly=true --no-daemon (BUILD SUCCESSFUL, ARM64 native CMake build). QNN staging is skipped in CPU-only mode.
- F-23 native-CI gap: GitHub Actions now installs the pinned Android NDK 27.2.12479018 and CMake 3.22.1, then configures and links the ARM64 JNI/pipeline shared library in a compile-only mode using explicit QNN/NCNN backend stubs. This compiles ffjni.cpp and the native pipeline without downloading the large ncnn archive or proprietary QNN SDK. Lint failure handling is now explicit with abortOnError=true. Verification: 97/97 Python regressions; the exact CMake configure/build command succeeded locally; the existing Gradle Robolectric, lintDebug, and Release Kotlin CI gates all succeeded. The emulator/instrumentation job is still open; F-01/F-02 fault scenarios are not claimed as device-tested.
- Closed audit finding F-01: API image decoding now checks encoded dimensions in ImageDecoder's header callback, rejects images above 16 million source pixels, and samples long edges above 4096 pixels before bitmap allocation. Oversized images receive HTTP 413 at both /source and /swap; ordinary decode errors remain HTTP 400. Removed the unused ContentGate.MAX_IMAGE_DIM constant. Verification: 100/100 Python regressions; 26 Kotlin/Robolectric tests, lintDebug, and Release Kotlin compilation all pass. The F-23 GitHub Actions run (#56) also completed successfully, including its ARM64 native compile step.
- Closed audit findings F-02 and F-30: every /swap_video request now stages to a unique api_in_ file under filesDir/tmp, writes to its own api_out_ file, and deletes both after their final consumer finishes. Partial uploads and route failures also clean their request file; server startup sweeps abandoned api_in*/api_out* files from both the former cacheDir location and filesDir/tmp. Before staging an upload the server requires more than 2 × MAX_UPLOAD bytes free; output creation rechecks for more than MAX_UPLOAD bytes. A low-space or unwritable-temp condition returns HTTP 507 with required and available MiB. Verification: 103/103 Python regressions; 32/32 Kotlin/Robolectric tests including overlapping uploads, unique paths, partial/output cleanup, stale-file sweep and HTTP 507; :app:lintDebug and :app:compileReleaseKotlin both BUILD SUCCESSFUL. Disk-space boundary behavior is injected in Robolectric; no physical-device disk-full stress test is claimed.
- Closed audit finding F-07: the API warm source is now one volatile immutable ApiWarmSource snapshot containing its BGR buffer and dimensions. /swap and /swap_video capture that snapshot once and pass it through the pipeline lock; the native source is reapplied by snapshot identity when another pipeline user intervenes. /health reads the snapshot once for source_set. Added concurrent publication regression coverage. Verification: 104/104 Python regressions, 33/33 Kotlin/Robolectric tests, :app:lintDebug, ARM64 CPU-only :app:assembleDebug, and :app:compileReleaseKotlin all BUILD SUCCESSFUL. This verifies source publication/ownership behavior; no physical-device inference or face-output test is claimed.
- Closed audit findings F-06 and F-21: LAN mode now generates a new 256-bit SecureRandom session token on every server start, validates it using constant-time comparison on protected routes, allow-lists the phone's local Host authorities, and requires same-origin HTTP Origin on every POST before the request body is read. Settings displays and copies the active token; the browser page accepts it in a password field and sends X-Auth-Token without persisting or embedding the secret. Loopback/USB clients remain token-free. GET / remains public; unauthenticated GET /health returns exactly {"ok":true}, while detailed health requires LAN authentication. Added docs/API.md with the client contract and HTTP cleartext limitations. Verification: 108/108 Python regressions; 39/39 Kotlin/Robolectric tests; :app:lintDebug (0 errors), ARM64 CPU-only :app:assembleDebug, :app:compileReleaseKotlin, and Node syntax validation of the embedded web UI all pass. No physical-device LAN penetration test or TLS transport is claimed.

- Closed audit findings F-11, F-18, F-19 and F-20: the API now emits the correct HTTP reason phrases for 413/422/507 and a numeric fallback for unknown codes; JSON strings escape all C0/DEL control characters without dropping data; HTTP request lines accept only GET/POST HTTP/1.1 origin-form targets and reject malformed spacing, absolute-form, encoded/dot/duplicate-slash paths; query components are percent-decoded exactly once with malformed/duplicate keys rejected; edit is parsed strictly and only a valid slider assignment enables the face editor. Invalid edit syntax is rejected before reading the request body or staging video files. Verification: 108/108 Python tests, 46/46 Kotlin/Robolectric tests, lintDebug (0 errors / 72 warnings), ARM64 CPU-only assembleDebug, and compileReleaseKotlin all BUILD SUCCESSFUL. Debug APK SHA-256: 0ccafbe903332caa481705905ee93663ef4aa3d0c2e695182ad8e9f727c13ab4. No physical-device API penetration test or native face-inference test is claimed.

- Closed audit findings F-13, F-14, F-16 and F-29: ApiServer shutdown now closes accepted client sockets, interrupts and joins workers for up to 2 seconds, and attempts native teardown only after every worker has terminated and the bounded PipeGuard acquire succeeds; on timeout it retains native state rather than releasing globals under a live job. PipeGuard now tracks an AtomicReference owner and returns false with a warning on unowned/double release rather than inflating its semaphore. NativePipe.ensureLoaded is synchronized. ApiServer rejects start() after stop() with a clear construction message and logs rejected request workers. Added loopback shutdown, bounded-owner, no-restart, permit-idempotence, and synchronized-load regressions. Verification: 54/54 Kotlin/Robolectric tests across 11 classes; 111/111 Python regressions; :app:lintDebug (0 errors / 72 warnings); ARM64 CPU-only :app:assembleDebug and :app:compileReleaseKotlin BUILD SUCCESSFUL. Debug APK SHA-256: 0a9a23d20b346ecbc018f04e7c26ccad0d696657a0757c610a7f70a5cb093faf. Tests ran in Robolectric and the host build environment; no physical-device native-job shutdown stress test is claimed.

## 2026-12-07

- Investigated the supplied realme RMX5303 / Android 16 report for build `0.9.41-mic-debug` (versionCode 115). It confirms optional hosted BFS returned a 1248 × 1888 result and the app saved to Pictures/FaceFusion; Android later recorded a low-memory process exit at 18:23:18. The supplied excerpt does not include PSS/RSS at exit, so it does not identify the exact allocation or prove the local NCNN pipeline caused the kill.
- Fixed the avoidable overlap on the hosted still-image path: it now acquires `PipeGuard`, invalidates the local preview and releases the process-global native pipeline before photo preparation/upload/inference. The hosted bitmap is no longer marked as a warm local native pipeline. The local Hyperswap path is unchanged. Added two failing-then-passing Python regression checks.
- Extended bug reports with Android's historical process-exit PSS and RSS counters (when reported by the system), with unit coverage for absent counters. This lets the next C71 report include measured memory at the time of termination rather than only the low-memory reason.
- Final validation after the preview-recovery adjustment: **55/55 Python tests**, **16/16 Kotlin/Robolectric tests**, `:app:lintDebug` (**0 errors / 69 warnings**), `:app:compileReleaseKotlin`, CPU-only Debug assembly and CPU-only Release assembly all passed with `-PcpuOnly=true`. Debug APK: 42,438,259 bytes, package `com.facefusion.mobile.debug`, versionName `0.9.41-mic-debug`, versionCode **116**, SHA-256 `7ca4db85f5e78102e26f316e34d559053ba7a64d399eb0dfe395080e8eb0ef65`. Unsigned Release APK: 32,682,793 bytes, package `com.facefusion.mobile`, versionName `0.9.41`, versionCode **116**, SHA-256 `95f6de3af254b974ed804461615b3447fd11483629a6a4f8d4e4e9fd1487e785`; it remains unsigned because no release keystore is provisioned. The Debug APK contains ARM64 `libffnative.so`, compiled QNN stub objects and no QNN/Vulkan shared-library dependencies. Installed the final Debug APK on the available Android 15 Pixel 9 emulator: MainActivity remained resumed, process PID 6042 stayed alive after 35 seconds, and no app fatal exception, UnsatisfiedLinkError or native fatal signal appeared in the inspected log window. This is launch-only emulator evidence; no new realme C71 run or native face-inference run is claimed.

## 2026-12-04

- Added real Android local unit-test sources using JUnit 4 and Robolectric: compatibility `ContentGate` allow/no-score behavior, `ModelPaths` low-memory/backend preference reads and build-scoped rejected-tier behavior plus exact ncnn core filenames, and `SwapOptions` defaults/editor parser clamping. Gradle now runs resource-aware JVM tests instead of reporting `NO-SOURCE`; **6 tests passed**.
- Confirmed unsupported ncnn processors (LivePortrait/EDTalk) were still routed into a model-download prompt despite having no `ModelPaths.filesFor()` mapping. The Swap screen request callback now blocks that dead-end with a localized runtime-unavailable toast; added a Python regression assertion.
- Verified **47/47** Python regressions, **6/6** Kotlin unit tests, CPU-only Debug APK assembly and Release Kotlin compilation (`-PcpuOnly=true`). QNN stub object files are present; ELF `NEEDED` list contains no QNN or Vulkan libraries.
- Fresh debug APK: `work/android/app/build/outputs/apk/debug/facefusion-mobile-0.9.41-debug.apk`, SHA-256 `83afabe2453d7e8ba692a97878155889be96b65af4c3d740e4ff2ffe0a423fc1`.
- API hardening decision: LAN binding remains an explicit opt-in with a Settings warning that now states there is no access token and limits it to trusted networks; the video request ceiling is reduced from 512 MiB to 256 MiB. The manifest network-permission comment now names model downloads, optional hosted BFS, and the user-enabled API. Added three API exposure regression checks.
- Full CPU-only `:app:assembleRelease` now also completes (**BUILD SUCCESSFUL**); the 32 MB artifact is intentionally `release-unsigned.apk` because no release keystore is provisioned. `apksigner verify` correctly rejects it as unsigned. Full debug lint passed with 0 errors and 72 warnings; Release `lintVital` also passed. Release SHA-256: `6ae8572d2409e62169adf356c8ca4b6261716d5b27d22cbd6f040a1c950f3d01`.
- Localized the new unavailable-processor message in Russian and Simplified/Traditional Chinese and replaced one unused `BoxWithConstraints` with `Box`. Full lint now passes with **0 errors / 72 warnings** after adding Russian, Simplified Chinese and Traditional Chinese translations for all 34 previously missing strings and removing the unused Compose scope. Debug and unsigned Release were rebuilt successfully. Latest Debug SHA-256 `83afabe2453d7e8ba692a97878155889be96b65af4c3d740e4ff2ffe0a423fc1`; Release SHA-256 `6ae8572d2409e62169adf356c8ca4b6261716d5b27d22cbd6f040a1c950f3d01`.
- Android 15 Pixel 9 emulator smoke-tested the freshly built APK: streamed install succeeded, `MainActivity` stayed resumed and PID 6000 remained alive after 30 seconds; measured app PSS 96,708 KiB / RSS 196,812 KiB. No package-specific fatal exception or `UnsatisfiedLinkError` was found. This is launch-only evidence; no model files or consented image fixtures were staged, so face inference/video remain unverified in this run and Realme C71 validation is still pending.

- API parser hardening: reject unsupported `Transfer-Encoding` (chunked), duplicate `Content-Length`, malformed/folded headers, control chars, and negative/non-decimal lengths instead of silently normalizing ambiguous framing. Added five parser JUnit tests plus three loopback socket integration tests; full suite now **14 Kotlin tests** and **47/47 Python tests** pass. The integration coverage verifies the static API page returns 200 and ambiguous framing returns 400 at the socket boundary.
- Re-ran full CPU-only `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease`; **BUILD SUCCESSFUL**. Debug SHA-256 `42a450c1452e85da37da2570889decc2d1d9613f2740470d54466ddc202bb65f`; unsigned Release SHA-256 `dc04af6a65ce29c9240ff6f9f6c7117d1c2164074448dc75c72899adc61cfce7`.
- Installed the new debug APK on Android 15 Pixel 9 emulator and confirmed the foreground activity/process and package-specific crash-free startup. The emulator emitted unrelated Bluetooth service aborts, not app crashes. Model inference was not attempted because model pairs and test portraits are absent from this workspace.

- Removed the Gradle package/label/version identity heuristic based on `ContentGate.kt` file presence. Stable identity is now the default; `-PdevBuild=true` explicitly selects `.dev`, `-dev`, the developer label, and `BuildConfig.DEV_BUILD=true`. Verified with `aapt dump badging`: stable package `com.facefusion.mobile.debug` / `0.9.41-mic-debug`; developer package `com.facefusion.mobile.dev.debug` / `0.9.41-dev-mic-debug`. Added the 48th Python regression.
- After this identity change, full CPU-only `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease` passed; **14 Kotlin tests**, **48/48 Python tests**, lint 0 errors / 72 warnings. Final stable debug SHA-256: `9ef5fc066f50ab9eec4f2e59ecb20ced4d01c94f774ccb7b03391ceb35567023`; unsigned release remains `dc04af6a65ce29c9240ff6f9f6c7117d1c2164074448dc75c72899adc61cfce7`.

- Removed a stale MainActivity comment claiming API bearer-token authentication was required; the LAN API is unauthenticated and the code/docs now explicitly say so. Corrected the strings.xml note that falsely attributed API messages to the inert ContentGate shim. Added a regression for the no-auth disclosure.
- Real Android 15 emulator API smoke: switched Remote API on in Settings (LAN toggle remained off), observed `API listening on http://127.0.0.1:8760`, and through `adb forward` verified `GET /` -> 200 and chunked `POST /source` -> 400. API service was force-stopped after the check. Full checks: **49/49 Python**, **14 Kotlin**, lint **0 errors / 72 warnings**, Debug and unsigned Release assembly successful. Latest debug SHA-256 `661c9e1b6f5c6c3d8585e8378b4d1acf509a4a00c8d2ee2ed7e6ff8d507e711f`; unsigned Release SHA-256 `3688abcc7db002248daee437299eb1569c388b9bc073792e21d1b415e0afe591`.

- Task 15 hygiene pass: removed 12 obsolete classifier model/status resource entries across four locales, rewrote misleading gate-era comments, fixed Gradle mojibake, and replaced stale/missing doc links. README, source inventory and classifier-removal verification now reflect current emulator/build evidence; the Dec 3 changelog section is in chronological position and duplicate BFS transport notes were removed.
- Added `NOTICE.md` and expanded the model licence audit using FaceFusion's catalogue and the published BFS/Qwen model cards: 2DFAN4 MIT, GPEN Non-Commercial, BFS LoRA MIT while the Qwen/Viggle base workflow is Qwen Research License non-commercial. No blanket root LICENSE is asserted because the source/model/assets have different terms and the app-source grant needs upstream confirmation.
- Added a regression for the removed classifier resource IDs. Python suite now passes **52/52**; Kotlin/Robolectric remains **14/14**.

- Final post-hygiene validation: **52/52 Python**, **14/14 Kotlin/Robolectric**, CPU-only Debug and unsigned Release assembly successful; lint improved to **0 errors / 69 warnings** after removing dead classifier strings. Debug SHA-256 `34fde14bb588d8a55983fe9874dc74b6bf9c4665da3e7bf4a552d07ca162f39e`; unsigned Release SHA-256 `2889f146cc26ffdde94c49730711cebd7e58e52d4d2a364ed266ba7b3cf86284`. The CI Gradle command also passed locally; GitHub-hosted execution is pending.

- Corrected the AndroidManifest API comment: `exported=false` protects intent entry, not the TCP socket; API is explicitly documented as unauthenticated, loopback-default and trusted-network-only when LAN is enabled. Updated the native tier-skip comment and inventory to include the 18 C++/header/CMake files. The hosted BFS flow has an actual confirmation dialog in `SwapScreen` before upload; consent is not inferred from a log message.
- Completed the second classifier-comment sweep across MainActivity, Batch, BatchService, VideoSwapper, LiveEngine, PlayerOverlay, SettingsScreen and SwapScreen. Remaining `gate` identifiers are explicitly retained ABI/state names or ordinary UI/file gating; no content-classifier call sites were reintroduced.
- Pinned optional hosted BFS to Hub revision `eae055aaafa6f4f0c0bea9b1e02975c3f2882092` using the public Space metadata API. Preflight compares `sha` before reading Gradio config or creating/uploading photo copies and fails closed on drift; added a regression.
- GitHub Actions first run exposed upstream `setup-android@v3` requesting the removed SDK `tools` package (job 47249695636). Switched the workflow to v4, whose release explicitly handles the deprecated package; the new run is pending.
- Added architecture, model-management, testing-strategy, measured-performance and troubleshooting docs, linked from README; measurements explicitly separate emulator data from unverified C71/QNN results.
## 2026-12-03

- Added an image-only native self-test mode that isolates still-image inference from MediaCodec, uses bounded source/target decoding, and verifies the processed face embedding is meaningfully closer to the requested source identity than to the original target.
- The image diagnostic saves and reopens its PNG, verifies dimensions, and separates swap timings from identity-validation timings. The regular user-facing processing path is unchanged.
- Validated one actual 640 x 800 NCNN CPU face swap on an Android 15 4.01 GB emulator: source/output identity cosine 0.8226 versus target/output 0.0651; app PSS returned to about 118 MB.
- Validated the normal VideoSwapper path with a 2-second, four-frame H.264 clip: MP4 finalized and decoded successfully (320 x 400, 2 fps, 4 frames). CPU-only emulator runtime was about 310 seconds; real-device performance remains unverified.
- Added regression checks for image routing, identity comparison and margin, timing separation, and PNG round-trip validation. Total Python source regression suite: 44/44 passing.

## 2026-12-02

- Hardened resumable model downloads: HTTP 206 responses must include a valid `Content-Range` matching the requested resume offset and the manifest's exact remaining suffix. If present, `Content-Length` must match the advertised range. HTTP 200 replacement responses are length-checked before existing partial bytes are discarded.
- Added a hard per-file write ceiling so an oversized server response cannot grow a model `.part` beyond the manifest size. Short transfers stay resumable; oversized partial files are discarded. Fixed truncated-size diagnostics to report the actual length before any cleanup.
- Added seven model downloader regression checks. Full Python suite passes **41/41**; Gradle test lifecycle and Kotlin Debug/Release compilation succeed (Android unit-test source sets remain `NO-SOURCE`).
- Rebuilt the CPU-only arm64 debug APK successfully (`./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace`, 39 actionable tasks). APK is 41 MB with SHA-256 `41113e08c377ed4ef2823c189987239ed7fff3d18b0a995e654b71813503b30c`.
- Installed and launched the updated APK on an Android 15 Pixel 9 emulator. `MainActivity` remained resumed and the app process stayed alive; the APK includes `arm64-v8a/libffnative.so`, with no `FATAL EXCEPTION` or `UnsatisfiedLinkError` in the inspected log window. This does not verify native model inference or realme C71 behavior.
- Confirmed the current Hugging Face and hf-mirror model URLs return the expected resumed `206` range (`bytes 16384-4097167/4097168`) for the sampled manifest file.

## 2026-12-01

- Added a fail-closed hosted BFS compatibility preflight before the app creates temporary upload copies or transmits either photo. The client fetches the bounded Gradio `/config` and verifies the expected Space ID, `/gradio_api` prefix, exactly one `face_swap` dependency, all nine ordered input types and labels, both output types, and the selected base-model/resolution values. A mismatch stops the operation with an explicit message that no photos were uploaded.
- Added five BFS regression checks. Verified the public Space `/config` live on 2026-12-01 (Gradio 6.28.0; expected nine inputs and two output types); this was a metadata/schema check only and uploaded no user images.
- Full Python suite passes **34/34**; `:app:test -x qnnStage` and Debug/Release Kotlin compilation succeed (Android unit-test source sets remain `NO-SOURCE`).
- Rebuilt the CPU-only arm64 debug APK with `./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace` (**BUILD SUCCESSFUL**, 39 actionable tasks). Fresh APK is 41 MB with SHA-256 `d32c8cf9caa614ca480ac0600c79d8ba8c3f45843b151c281e58136ce0549a40`.
- Installed and launched the updated APK on an Android 15 Pixel 9 emulator. The app process remained alive and Android loaded `arm64/libffnative.so`; no `FATAL EXCEPTION` or `UnsatisfiedLinkError` appeared in the inspected log window. This is packaging/launch validation, not face inference or realme C71 validation.

- Hardened the hosted BFS Gradio event flow: event-stream consumption is capped at 2 MiB of raw bytes before line buffering, returned event IDs must match a restricted 1-128 character token before URL path construction, cancellation is checked while reading upload/submit JSON responses, and redirects are disabled on every Gradio connection.
- Added three focused BFS regression checks. Full Python suite passes 29/29; Gradle Debug/Release Kotlin compilation and `:app:test -x qnnStage` pass (Android unit-test source sets remain `NO-SOURCE`).
- Rebuilt the pinned ncnn Android arm64 CPU archive from upstream commit `e8a008917ed6e477b14abf48ccb3a95fe6a778f6`, staged it locally, and completed a clean `./gradlew clean :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace` build. The 39 MB APK packages `arm64-v8a/libffnative.so` and no QNN/Vulkan runtime libraries.
- Installed and launched the fresh APK on an Android 15 Pixel 9 emulator. Android loaded `libffnative.so` successfully; no `FATAL EXCEPTION` or `UnsatisfiedLinkError` appeared in the inspected log window. Model inference and actual-device workflows remain unverified.

## 2026-11-30

- Hardened model-manifest parsing: response bodies are capped at 4 MiB, file sizes must be positive, SHA-256 values must be 64 hexadecimal characters, repository-relative paths reject traversal/absolute paths, and duplicate local filenames are rejected before download.
- Added five model-manifest safety regression checks. Full Python regression suite passes 26/26; Kotlin Debug and Release compilation passes. Android unit-test source sets remain `NO-SOURCE`; full APK/device validation still requires the ignored staged ncnn Android archive.
- Hardened hosted BFS transport: source and multipart uploads stream with a 40 MB per-image ceiling and cancellation checks; result images and JSON responses are bounded; result URLs are restricted to HTTPS on the configured Hugging Face Space host with redirects disabled; HTTP connections are disconnected on every exit path.
- Added five BFS transport safety regression checks. Full Python regression suite passes 21/21; Gradle Debug and Release Kotlin compilation passes through `:app:test -x qnnStage` (unit-test source sets remain `NO-SOURCE`). Full APK/device validation remains blocked in this clean checkout because the ignored staged ncnn Android archive is not present.


- Added BFS as a separate optional hosted still-image route. Hyperswap and the existing local ncnn model inventory remain intact and unchanged; the app warns and asks before uploading images to Hugging Face.
- Built a fresh CPU-only debug APK with the pinned ncnn arm64 CPU library, installed it on an Android 15 emulator, and completed actual BFS inference. Verified the generated still image displays and saves to the gallery. Local/offline BFS and video/batch/live BFS remain open.
- Corrected the roadmap to record the user-requested BFS Best Face Swap integration as a
  separate, currently unimplemented requirement. Explicitly distinguished BFS LoRA adapters
  from the existing FaceFusion/Hyperswap model pack and ncnn CPU backend. Added the required
  base-model/runtime compatibility and 6 GB CPU-only device feasibility gates.
- Added an explicit `-PcpuOnly=true` Android build mode. It skips QNN SDK staging, compiles QNN compatibility stubs, links the staged static ncnn CPU archive, and excludes QNN runtime libraries from the APK.
- Added a CMake `FF_NCNN_VULKAN` switch and conditional glslang linking so a Vulkan-free ncnn build has no Vulkan/glslang link dependency.
- Added a JNI capability query so Settings hides GPU unit controls when the APK was built without Vulkan.
- Built upstream ncnn commit `e8a008917ed6e477b14abf48ccb3a95fe6a778f6` for Android arm64 with OpenMP on and Vulkan off; staged the 76.3 MB static archive locally (ignored by Git).
- Verified `./gradlew :app:assembleDebug -PcpuOnly=true --no-daemon --stacktrace` completed successfully; QNN staging was skipped. APK inspection confirmed AArch64 `libffnative.so` and no packaged QNN/Vulkan runtime libraries.
- Dropbox `/faceswap` was checked: its 17 current files are source/strings only, with no ncnn archive, ONNX exports, or model weights. The hosted `ncnn_preview` manifest supplies the core detector, landmark, recognizer, hyperswap 1a, and optional gpen pairs.
- Downloaded and SHA-256 verified the published core ncnn model pairs plus optional `gpen`, then ran a host x86 CPU smoke test through the same ffnn dispatcher: yoloface, fan2d, arcface, hyperswap 1a, and gpen all executed with finite output tensors.
- Ran the full Python source regression suite (16/16 passed) and a clean forced CPU-only APK build (`./gradlew clean :app:assembleDebug -PcpuOnly=true --no-daemon --rerun-tasks`, BUILD SUCCESSFUL). The current APK self-test on the emulator selected ncnn with the CPU unit pinned; without models installed for that package it returned the expected missing-detector error.
- Added `tests/ncnn_cpu_smoke.cpp` and `tests/run_ncnn_cpu_smoke.sh` so model graph execution can be repeated without committing model weights or ncnn source.
- Installed and launched the debug APK on an Android 15 `sdk_gphone64_x86_64` emulator (API 35; ABI list includes x86_64 and arm64-v8a). Android loaded the APK's arm64 `libffnative.so` through the emulator's arm64 translation layer, MainActivity appeared, and no app fatal exception or `UnsatisfiedLinkError` was logged.
- Corrected Settings inventory/runtime wording so a Vulkan-free build is labelled `CPU models` and never claims GPU acceleration; added a regression test for this UI contract.
- Pushed the published ncnn model files to the emulator. The app reported `backend: ncnn` and `vulkan: NO, everything on the CPU`; a retry with only the four required core model pairs (GPEN removed) was killed by the 2.5 GB emulator's low-memory killer at about 754 MB RSS / 1.25 GB PSS while the minimum memory watermark was breached. This did not complete an Android inference test.
- Remaining limitations: LivePortrait, edtalk, and fan685 do not have ncnn model pairs in the current published set. No realme C71 handset was attached, and Android model downloads/inference, image/video/live/batch workflows, target-device memory, and thermal behavior remain unverified.

## 2026-11-29

- Added adaptive ncnn CPU inference threading: up to two workers in low-memory mode and up to four otherwise.
- Explicit CPU selection now skips Vulkan device enumeration; automatic mode still discovers an available GPU and falls back to CPU when none is present.
- Expanded automatic low-memory activation to Android low-RAM devices and devices reporting under 6 GiB total RAM; updated Settings descriptions in English, Russian, and Chinese.
- Added three CPU fallback regression checks. Python regression suite passes 7/7 and Kotlin Debug compilation passes.
- CPU APK verification remains blocked: this checkout has no staged ncnn Android archives, and QNN SDK/CMake prerequisites are still absent. No native build or CPU-only device test has passed.

- Imported the 109-file Android application project from upstream commit
  `afe1467e4c50c05c401283caedd3795d9d2d88d1` under `work/android/`.
- Compared the Dropbox `/faceswap` snapshot with upstream and documented file/version
  differences in `SOURCE_INVENTORY.md`.
- Removed mandatory NSFW classifier loading and inference from the native processing
  pipeline.
- Removed NSFW model requirements from model-path resolution, model downloads, app
  preflight, and Settings inventory.
- Removed dormant NSFW aliases and stale classifier-specific placement/probe comments
  from the native NCNN/QNN interface and initialization code.
- Retained no-op Kotlin/JNI compatibility interfaces.
- Added build, source, licensing, and implementation documentation.
- Hardened model downloads with bounded manifest HTTP timeouts, preserved early Cancel
  actions, and atomic replacement after checksum verification.
- Recorded the exact local build-environment failure: JDK 17, Android SDK/NDK, QNN SDK,
  and the uncached Gradle 8.13 distribution are unavailable; wrapper bootstrap fails on DNS.
- Added a single-flight service-start guard so rapid repeated taps cannot launch
  concurrent workers that corrupt the same resumable model file.
- Removed obsolete `ContentGate` calls from source/target registration, preview, player,
  video, portrait, batch, self-test, and the HTTP API; removed the preview engine's gate
  callback while retaining no-op Kotlin/JNI compatibility interfaces.
- Added four Python regression checks for the no-classifier call-site contract and inert
  compatibility shim.
- Verified Gradle configuration, Kotlin Debug/Release compilation, and the Gradle test
  lifecycle on a remote JDK 17 / Android SDK 35 host. The test source sets are `NO-SOURCE`.
- Full APK/native build remains blocked at `:app:qnnStage` by the missing Qualcomm
  QAIRT/QNN SDK (`QnnBackend.h`); Android CMake 3.22.1 is also absent. No device test passed.
- Android lint reports 29 existing project errors and 72 warnings, in unchanged UI and
  translation resources; none of the changed Kotlin files has a lint error.

## 2026-12-15 — Agent 1 JNI exception-safety supplement integrated

- Integrated the delivered JNI hardening supplement into the repository's existing native boundary rather than replacing the existing pipeline. JNI array-length reads now go through one exception-aware helper; JNI byte/float/int array writes are checked and pending Java exceptions are cleared and reported through the native error diagnostic.
- Removed redundant unchecked frame-length queries after the existing bounded BGR validation. Added a jsize multiplication guard for the n × 512 lip-reference buffer before size calculation and allocation, and applied checked length handling to optional JNI arrays used by tunables, face editor, PCM, YUV planes and Live output buffers.
- Extended the existing JNI regression module to check the centralized length helper, write-side exception cleanup, optional array guards, lip-reference overflow ordering, and native/Kotlin declaration counts (65 each).
- Verification in the integration workspace: **173/173 Python regressions passed**, **2/2 native host executables passed** (ffjni_buffer_test and ffjni_guard_test), git diff --check passed, and the source contains one direct GetArrayLength call (inside the checked helper) plus three direct Set*ArrayRegion calls (inside the checked writer helpers).
- Android Gradle/Kotlin/lint and Android NDK compilation of this supplement were not run locally: the Gradle 8.13 wrapper download timed out, and the workspace did not have the configured Android NDK/CMake installation. The untouched main baseline CI had passed before this change; a new GitHub Actions run for the integrated commit is required before Part 2 handoff.
- Audit traceability limitation: the supplied Agent 1 report and current repository history do not include the historical text for F-08, F-09, F-10, F-12, F-15, F-17, F-22 and F-24 through F-28. These IDs remain **unclassified/deferred**, not marked fixed or absent. This supplement does not replace the missing original audit memo and does not claim physical-device validation.
# Changelog

## 2026-12-18 — explicit assignment workflow and video hard-stop (in progress)

- Added a revision-bound immutable face-assignment snapshot policy. Save requires every detected person to have a valid source assignment or Keep Original; target/source-list revisions invalidate the saved lock.
- Changed per-person selection so tapping a person only highlights them. Selecting another source no longer silently reassigns the highlighted person. Assignment is an explicit action; saved mappings stay locked until Edit Assignments.
- Added Save Assignments, Edit Assignments and an explicit Swap Now action for still-image face swaps. Face-swap preview warm-up is analysis-only and no longer automatically invokes the swapper when a target is loaded.
- Added a busy guard around assignment so rapid taps cannot race native assignment calls.
- Changed video Cancel to abort the active uncommitted segment after the current native frame call returns, skip normal encoder-EOS/final-output handling, tear down media resources and discard the partial file. User cancellation is classified as CANCELLED, not recoverable interruption.
- Verification: full Kotlin/Robolectric suite passed (93 tests) with ./gradlew :app:testDebugUnitTest -x qnnStage --no-daemon; Android lint passed with ./gradlew :app:lintDebug -x qnnStage --no-daemon; git diff --check clean.
- APK assembly was attempted but blocked because work/android/ncnn/lib/libncnn.a is not staged in this environment; no APK was produced. Not yet verified: Compose/manual flow, physical-device cancellation latency, pause/resume regression, detector-first model loading, cached face-identity reuse and persistence across process death.

