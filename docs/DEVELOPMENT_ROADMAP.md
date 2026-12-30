# Potara Face Fission
## Development Roadmap & AI Handover

**Destination:** https://github.com/samredwings/Potara_Face_Fission  
**Upstream reference:** https://github.com/AbrahamPaulJ/facefusion-mobile  
**Additional source snapshot:** Dropbox `/faceswap`  
**Platform:** Android | **Stack:** Kotlin, JNI, C++, Gradle, Android NDK  
**Status (2026-12-19):** This file is retained as historical project and source-recovery context; its older status statements and commit references are not authoritative for current main. Use [`IMPLEMENTATION_PLAN.md`](IMPLEMENTATION_PLAN.md) as the active execution plan. Last CI-verified main is `582482d38ba1fa42bcd898161a444e7bfc86a8a3`; Android CPU/JVM checks and CPU/Vulkan ARM64 NCNN APK workflows passed. The main branch now includes centralized M1 face-assignment session state, identity validation before Save, hosted-token host scoping, production test-key seam removal, dead ContentGate cleanup, exact hosted-processor consent and the API `specialUse` foreground-service declaration. Fresh CPU/Vulkan debug APKs from that exact commit are recorded in the active plan. Physical RMX5303 acceptance, hardware codec cancellation, Android service lifecycle validation, real memory/thermal/performance measurements and release signing remain open.

## 1. Project objective

Build a complete, reproducible Android face-swapping application based on the original FaceFusion Mobile project. Preserve face detection and face-swapping functionality, audit and simplify the processing architecture, remove the obsolete NSFW/content-classification dependency from the core processing path, and document the project so another AI agent or developer can continue independently.

### Priorities

| Priority | Work |
|---|---|
| P0 | Import complete upstream source; establish baseline build; audit and remove content-classification dependency without breaking face detection/swapping |
| P1 | Reliable model management; image and video regression testing; Kotlin/JNI/native integration |
| P2 | Live processing validation; memory/performance optimization; UI improvements; release preparation |

## 2. Verified starting point and cautions

The destination repository originally contained planning documents only. The complete
109-file Android project tree is now imported under `work/android/` from upstream commit
`afe1467e4c50c05c401283caedd3795d9d2d88d1`. The import and source provenance are
documented in `docs/SOURCE_INVENTORY.md` and `docs/UPSTREAM_SOURCE.md`.

The Dropbox `/faceswap` folder contains a 17-file partial snapshot, not a complete Android
project. The principal Kotlin/JNI/C++ files were compared with upstream; the model downloader
variants and disabled ContentGate stub differed and are documented in the source inventory.
The imported project uses the current upstream tier downloader as its base and retains this
fork's no-classifier behavior.

The first implementation pass removes the classifier model from native initialization,
required-model checks, model downloads, Settings inventory, and processing preflight. The
follow-up call-site pass also removes the inert checks from `MainActivity` and `ApiServer`,
removes the classifier callback from `PreviewEngine`, and retains only the no-op Kotlin/JNI
compatibility seams required by the stable app identity and older interfaces.

A provisioned Android build host now verifies the ncnn CPU-only native/APK path as well as Gradle configuration and Kotlin Debug/Release compilation. The proprietary QNN build remains gated on the QAIRT/QNN SDK (`QnnBackend.h`); this is not a blocker for the explicit CPU-only build. Emulator packaging/launch is verified, but model inference and end-to-end workflows on the realme C71 remain open.



## 3. Repository recovery and source control

The complete upstream Android project is now imported under `work/android/`. The pinned
source commit is recorded in `docs/UPSTREAM_SOURCE.md`; the Dropbox comparison is in
`docs/SOURCE_INVENTORY.md`.

**Source-control rule: all work stays directly on `main`. Do not create branches and do not
force-push.** Before every commit, inspect the current `main` head and build the next tree
on that exact head. Update the branch only with an expected-SHA check so concurrent work
cannot be overwritten. Keep upstream attribution and licensing notices intact.

The original upstream repository remains the reference source:
`https://github.com/AbrahamPaulJ/facefusion-mobile`.
Do not replace the imported project wholesale with a newer upstream snapshot. Compare
specific files and preserve this fork's working changes first.


## 4. Target architecture

```text
Android UI / MainActivity
  |-- Image workflow --> PreviewEngine --+
  |-- Video/live -----> LiveEngine ------+--> NativePipe.kt
                                           --> JNI (ffjni.cpp)
                                           --> Native pipeline (ffpipe.cpp)
                                                |--> Face detection
                                                |--> Face alignment/preprocessing
                                                |--> Face swapping
                                                +--> Output generation

ModelDownload.kt / ModelPaths.kt
  --> Model inventory and storage
  --> Native model initialization
```

Responsibilities:
- **Kotlin/UI:** media selection, permissions, sessions, progress, cancellation, error presentation.
- **PreviewEngine/LiveEngine:** image, video, preview, or live orchestration as supported by upstream.
- **NativePipe/JNI:** stable Kotlin-to-native API, parameter validation, status/results, resource lifecycle.
- **C++ pipeline:** face detection, preprocessing, swapping, frame processing, output.
- **Model management:** one authoritative inventory, downloads, integrity checks, paths, and diagnostics.

Do not redesign working upstream components before the baseline is built and tested.

## 5. Content-classification dependency removal

Goal: remove the NSFW/content-classification model and verdict as mandatory dependencies of core processing. Preserve face detection, face recognition if required by the implementation, face swapping, input validation, memory safety, and error handling.

### Audit

Search the complete repository, including Kotlin, C++, CMake, Gradle, resources, manifests, model manifests, and scripts:

```bash
grep -RniE 'ContentGate|nsfw|nsfwq2|NSFW|content_verdict|content_check|classification' .
```

Map every match to its caller and runtime effect. Classify each as active, dead, unrelated, or required for another feature.

### Implementation sequence

1. Identify all ContentGate functions/constants and all callers.
2. Trace the full path from MainActivity and processing engines through NativePipe/JNI into C++.
3. Inspect native initialization and remove only the mandatory classification-model load.
4. Remove only the verdict-based block that prevents the swap pipeline from running.
5. Consolidate duplicate Kotlin gate definitions; update callers consistently or remove dead references.
6. Update model inventory and download requirements so classification models are not mandatory.
7. Preserve required face detector, swapper, and other pipeline models.
8. Check Kotlin declarations against JNI names/signatures.
9. Build Kotlin and native code.
10. Run image/video regression tests.

Do not merely lower a threshold. Do not delete files blindly before tracing references. Do not remove face detection or face-swapping code.

### Acceptance criteria

- Startup and core processing do not require an NSFW model.
- No content-classification inference is required before swapping.
- No active content-classification inference or required classifier-model dependency remains; compatibility shims may remain.
- Face detection and swapping still work.
- Native initialization reports missing *required* models accurately.
- Kotlin compilation, native compilation, and regression tests pass.

## 6. Phased roadmap

### Current verified phase status (updated 2026-12-15)

- **Phase 0, source recovery:** complete. The complete Android project is under `work/android/`; source provenance and inventory are documented.
- **Phase 1, build/CI baseline:** Android CI and both CPU ARM64 and Vulkan ARM64 APK workflows passed for `b144918feea6d15412f7c1cedae77f5bae7d1c4a`. The recorded test strategy reports 154 Python regressions, 68 Kotlin/Robolectric tests, lint with 0 errors, Release Kotlin compilation/resource shrinking, ARM64 native compile-only coverage and native buffer-boundary tests. CI success does not establish physical-device output quality.
- **Phase 2, classifier removal:** complete in the active processing path. Compatibility shims may remain for API/JNI stability; no classifier model is a required core-processing dependency.
- **Phase 3, model management:** implementation is substantially present, including resumable downloads, manifest validation, checksum verification, model inventory and backend-aware availability. Physical target-device download/load validation remains open.
- **Phase 4, Image Swap:** still-image selection, preview, processing and save paths exist; emulator inference smoke is recorded in `docs/TESTING_STRATEGY.md`. Physical ARM64 acceptance remains open.
- **Phase 5, Video Swap:** decoder/native/encoder path exists, including frame progress and cooperative cancellation. Single-video conversion is still launched from `MainActivity.lifecycleScope` and is cancelled on Activity stop. Durable background execution and segment-level recovery remain open.
- **Phase 6, Live:** the Live workflow is present and exposed in the stable package. Physical-device camera/lifecycle/thermal acceptance remains open.
- **Batch groundwork:** `BatchService` owns the batch coroutine and exposes pause/resume/cancel notification actions; `BatchJobStore` persists an atomic job manifest and frame progress. A process-death-interrupted current clip restarts from its beginning; it is not yet a segment-resumable job.
- **Preview:** the draggable before/after slider and seek/trim preview exist. During conversion, only the processed frame is sent by the current `VideoSwapper.onFrame` callback, so the original pane does not advance in lockstep.
- **Library/About/icon:** saved-face picking and media save/export paths exist, but there is no unified Library destination; About still contains coffee/other-project promotion; the manifest still has one static launcher icon and no selectable launcher aliases.
- **Next execution source of truth:** `docs/IMPLEMENTATION_PLAN.md`. It records the status above and the remaining implementation/acceptance sequence.
### Phase 0: Source recovery
- [x] Import the complete Android project under `work/android/`.
- [x] Record the pinned upstream commit SHA in `docs/UPSTREAM_SOURCE.md`.
- [x] Compare the Dropbox snapshot with upstream and record differences.
- [x] Inventory Kotlin, JNI, C++, Gradle, resources, and licensing.
**Exit:** complete Android source tree is present in the destination repository. Build verification is Phase 1.

### Phase 1: Baseline build
- Inspect Gradle wrapper/plugin, JDK, SDK, NDK, CMake, dependencies, manifest, and ABI settings.
- Build untouched source and run available tests.
- Record exact commands, environment, warnings, and failures.
**Suggested commands:** `./gradlew tasks`, `./gradlew assembleDebug`, `./gradlew test`.
**Exit:** successful baseline build or a fully documented list of blocking issues.

### Phase 2: Remove obsolete classification dependency
- Complete audit and call graph.
- Update Kotlin, JNI, C++, model inventory, and download logic.
- Verify initialization and swapping.
**Exit:** all acceptance criteria in Section 5 pass.

### Phase 3: Model management
- Create one authoritative model inventory.
- Document each model's purpose, format, version/source, checksum, destination, and license.
- Handle interrupted downloads, duplicate downloads, missing/corrupt files, and storage errors.
- Verify Kotlin and native paths match.
- The hosted manifest parser caps JSON at 4 MiB and validates positive byte sizes, 64-character SHA-256 digests, repository-relative non-traversing paths, and unique flattened local filenames before any download starts. The downloader now validates every HTTP 206 `Content-Range` against the requested offset and manifest total, checks `Content-Length` against the advertised range, and enforces the manifest byte ceiling before writing each buffer. If a server ignores Range, existing partial bytes are discarded only after a full-length replacement response is confirmed. Short transfers remain resumable; oversized partial files are removed; size-mismatch diagnostics preserve the actual byte count. Twelve focused model-manifest/download checks cover these rules. On 2026-12-02, all 41 Python regression checks, Gradle test lifecycle, and Kotlin Debug/Release compilation passed; the CPU-only APK was rebuilt and installed/launched on Android 15. The live Hugging Face and hf-mirror route returned a valid `206` response with `Content-Range: bytes 16384-4097167/4097168` for a resumed model-file probe. Target-handset download and model-initialization validation remain open.
**Exit:** required models download, validate, locate, and initialize reliably.

### Phase 4: Image workflow
Test image selection/decoding, orientation, single and multiple faces, no-face input, face selection, swap, output encoding/saving, large images, and failure recovery.
**Exit:** valid output, stable execution, clear errors, original inputs unchanged.

### Phase 5: Video workflow
Audit decoding, frame extraction, processing, tracking/per-frame detection, encoding, audio preservation if upstream supports it, temporary files, long videos, resolution and frame-rate limits.
**Exit:** playable output, resources released, documented limits, no uncontrolled memory growth.

### Phase 6: Live workflow
Audit camera permissions, initialization, frame delivery, native integration, preview rendering, lifecycle interruptions, camera switching if supported, thermal and memory behavior.
**Exit:** stable operation on supported devices or documented unsupported cases.

### Phase 7: Performance and stability
Profile model load time, RAM, native allocations, bitmap/frame buffers, threading, JNI lifetimes, CPU/GPU paths, thermal throttling, and long-running sessions. Measure before optimizing. Do not assume all models can remain resident in memory. The ncnn CPU path now caps inference at two workers in low-memory mode (otherwise up to four), skips Vulkan initialization when CPU is explicitly pinned, and automatically enables the low-memory model configuration on Android low-RAM devices or devices reporting under 6 GiB total RAM. The ncnn CPU archive is now linked into a reproducible QNN-free, Vulkan-free Android APK build. The host x86 CPU graph smoke test passes for the required detector, landmark, recognizer, hyperswap 1a, and optional gpen models. The arm64 APK installs and launches on an Android emulator, and its runtime probe selects ncnn with Vulkan disabled. A device-side model-load self-test on the 2.5 GB emulator was killed by the low-memory killer; even with optional GPEN removed, the core model set reached about 754 MB RSS / 1.25 GB PSS and breached the emulator memory watermark, so Android inference is not yet verified. Remaining: run the same test on the realme C71 6 GB CPU-only target and verify model loading, image/video/live/batch workflows, peak RAM, and sustained thermal behavior. LivePortrait and EDTalk also remain unsupported in the published ncnn model set.

### Phase 8: UI/UX
After core workflows work, consider progress, cancellation, model status, useful errors, preview, save/share, and processing history. Preserve existing behavior unless a change is justified.

### Phase 9: Release
Run clean build and regression suite; test supported Android versions/devices; review permissions, source/model licenses, attribution, release notes, signing, and reproducible build instructions.

## 7. QA test matrix

| Scenario | Expected behavior |
|---|---|
| Fresh install | App launches or gives actionable setup error |
| Classification model absent | No core startup dependency |
| Required detector/swapper absent | Clear diagnostic |
| Corrupt model | Integrity validation failure |
| No face | Graceful result/error |
| One/multiple faces | Existing supported behavior preserved |
| Portrait/landscape | Correct orientation |
| Large image | Stable or clear resource-limit error |
| Invalid image/video | Graceful failure |
| Short/long video | Valid output or documented limits |
| Camera permission denied | Clear explanation |
| Camera unavailable | Graceful failure |
| App backgrounded | Resources/session handled safely |

Use a small, permission-cleared, appropriately licensed regression dataset: single-face, multi-face, no-face, portrait, landscape, and short video samples. Record test input identifiers and expected outcomes without committing private user media.

## 8. Device and performance target

Include the user's realme C71 (RMX5303, 6 GB RAM class, CPU-only) as the first target device, but do not assume it is the only supported device. Record Android version, ABI, available RAM, model sizes, peak memory, processing time, thermal behavior, and failure conditions. Set realistic device requirements based on measurements.

## 9. Licensing and security

- Preserve upstream copyright and license notices.
- Review the upstream FaceFusion/OpenRAIL-AS terms and every model's separate license before redistribution.
- Do not assume source-code licensing grants rights to redistribute model weights.
- Do not commit API keys, signing keys, passwords, private tokens, or user media.
- Document third-party dependencies and notices.
- Review permissions and data handling before release.

## 10. AI coding agent operating instructions

You are the lead Android/Kotlin/JNI/C++ engineer continuing Potara Face Fission. The repository is the source of truth.

Mandatory rules:
1. Inspect before editing.
2. Build the untouched project before refactoring.
3. Read complete relevant files and trace callers.
4. Preserve working behavior and upstream attribution.
5. Do not invent APIs, model names, paths, or build settings.
6. Do not replace large source files with simplified examples.
7. Avoid blind global replacements.
8. Do not remove face detection or face swapping.
9. Verify JNI signatures and native resource lifetimes.
10. Do not claim a build/test/commit succeeded without tool output.
11. Make small, focused commits.
12. Update docs and changelog with every significant change.
13. Report blockers honestly and provide exact logs/commands.

### First assignment for the next AI

Continue from the current `main` head. First run the baseline Android build using `docs/BUILD_INSTRUCTIONS.md`, record the exact environment and logs, and fix compile/link issues caused by the source import or classifier-removal pass. Then run the Kotlin/JNI/native and image/video/live regression checks in the QA matrix. Do not begin unrelated refactoring until the current changes compile and the baseline behavior is measured.

### Required phase report

For every phase, report:

```text
PHASE:
OBJECTIVE:
FILES INSPECTED:
FILES MODIFIED:
FILES CREATED:
FILES REMOVED:
DEPENDENCIES CHANGED:
IMPLEMENTATION DETAILS:
BUILD COMMAND:
BUILD RESULT:
TESTS PERFORMED:
TEST RESULTS:
KNOWN ISSUES:
GIT COMMIT:
NEXT PHASE:
```

## 11. Documentation status

### Present

- `README.md`
- `docs/DEVELOPMENT_ROADMAP.md`
- `docs/SOURCE_INVENTORY.md`
- `docs/UPSTREAM_SOURCE.md`
- `docs/BUILD_INSTRUCTIONS.md`
- `docs/CONTENT_GATE_REMOVAL.md`
- `docs/LICENSE_AUDIT.md`
- `docs/CHANGELOG.md`
- `docs/ESCALATION_PROTOCOL.md`
- `work/android/BUILDING.md`

### Planned after baseline build

- `docs/PROJECT_OVERVIEW.md`
- `docs/ARCHITECTURE.md`
- `docs/MODEL_MANAGEMENT.md`
- `docs/TESTING_STRATEGY.md`
- `docs/PERFORMANCE_REPORT.md`
- `docs/TROUBLESHOOTING.md`

Do not fill these with assumed results. Architecture, testing, and performance documentation
must be grounded in the actual source and measured build/device runs.


## 12. Required BFS Best Face Swap integration — optional hosted image route implemented; offline path open

BFS is an optional additional face-swap route. The current on-device Hyperswap path remains
available and unchanged.

### Candidate source and model contract

- Candidate adapter source: `Alissonerdx/BFS-Best-Face-Swap`. The hosted demo's workflow is
  `bfs_head_v1_qwen_2.1`, paired with Qwen Image 2.1 and optionally the Viggle turbo LoRA.
  The adapter, matching base model, and license terms must be considered together.
- BFS is a Diffusers LoRA adapter, not a standalone ncnn graph. The hosted Space documents
  image 1 as target/body and image 2 as reference face; reversing these inputs breaks the
  intended operation.

### Current integration status

- The Swap screen offers **BFS online (optional)** for still photos. It uploads the chosen
  source face and target only after explicit confirmation, runs the public
  `hugging-apps/bfs-best-face-swap` Gradio `/face_swap` endpoint, downloads the result,
  displays it, and reuses the existing Save action.
- The Space's live revision was checked at SHA
  `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`. Its upload, inference job, and result flow
  completed against the published example photos and in the Android 15 emulator.
- Rechecked the live Space on 2026-12-01: the public Space API reports revision `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`, and Gradio `/config` still exposes the nine `face_swap` inputs in the order used by the Android client. The live `app.py` contract confirms argument 1 is `reference_face` (mapped to `<image2>`) and argument 2 is `target_image` (mapped to `<image1>`); the Android payload order is correct. This was a schema/source check only, with no user image uploaded.
- The hosted path is image-only and requires network access. The public Space can change
  independently, has its own availability and quotas, and processes uploaded photos on
  Hugging Face. The app warns that the Qwen base model has non-commercial terms before
  upload; users must have permission to use selected images.
- The Gradio event stream is capped at 2 MiB of raw bytes before line buffering; returned event IDs are validated before being appended to the endpoint path; JSON response reads observe cancellation; and redirects are disabled on all Gradio HTTP connections. Five additional regression checks cover the new service-contract preflight: before creating temporary upload copies or transmitting either photo, the app fetches `/config` (bounded to 1 MiB) and checks the expected Space ID, `/gradio_api` prefix, exactly one `face_swap` dependency, nine ordered input types/labels, two output types, and the submitted base-model/resolution choices. A live `/config` check on 2026-12-01 matched all these expectations (Gradio 6.28.0); no user photos were uploaded for this check. The full Python suite passes 34/34, Gradle test lifecycle and Kotlin Debug/Release compilation pass, and a fresh CPU-only APK assembles, installs and launches on an Android 15 Pixel 9 emulator with `libffnative.so` loaded. This verifies contract detection, packaging and launch, not a new live inference request or target-handset behavior.
- The client streams source and upload files with a 40 MB per-image bound and cancellation
  checks, caps result-image and JSON response reads, restricts returned result URLs to HTTPS
  on the configured Space host, and disconnects HTTP connections on every exit path. The
  additional `/config` preflight fails closed on identity/schema drift before reading either
  photo. Source-regression checks cover both transport safeguards and the preflight boundary.
  These checks do not replace a live inference request or target Android device test.
- Existing FaceFusion Mobile ncnn models remain intact and are not relabeled: local
  Hyperswap stays the default on-device path. No existing weights were removed or replaced.
- Local/offline BFS, video, batch, and live BFS remain open.

### Remaining work

1. An app-side fail-closed schema preflight is implemented and was matched against the live `/config` on 2026-12-01. An immutable Space revision pin or controlled proxy is still required before release because the public service implementation can change while preserving a similar schema.
2. Add a repeatable image regression test using consented inputs, checking image decode,
   dimensions, and saved output.
3. Prove a specific BFS adapter/base/runtime on the 6 GB CPU-only target. Measure model
   bytes, peak memory, load and inference time, CPU use, and thermal behavior. Do not call
   hosted inference offline support.
4. Consider video, batch, or live extensions only after cost, privacy, latency, frame-time,
   and memory behavior are measured.

**Hosted image milestone:** previously exercised on Android 15 with a successful BFS request, result review, and gallery save. Transport safety hardening and a fail-closed live-schema preflight are now implemented; the updated app builds and launches on Android 15. The 2026-12-01 public `/config` compatibility check is a metadata/schema test only, not an image inference run. Immutable service revision pinning/proxying, a repeatable consented-image regression, updated end-to-end BFS inference, target-device validation, and local/offline BFS remain OPEN.

## Validation update (2026-12-03)

### Verified on the available Android sandbox

- Four required NCNN CPU model pairs were downloaded through the app's own model manager and loaded by the ARM64 native library.
- A still-image swap completed through NativePipe.processFrame on Android 15 / 4.01 GB emulator RAM. The output PNG was saved and reopened. Face-embedding cosine was 0.8226 to the requested source versus 0.0651 to the original target, exceeding the diagnostic 0.05 identity margin.
- The normal VideoSwapper path completed a 2-second / four-frame H.264 clip. The resulting MP4 reports 320 x 400, 2 fps, 4 frames and decodes without errors.
- Peak app PSS was approximately 1.98 GB during native inference and fell to about 118-127 MB after the native pipeline released its working memory.
- Python regression tests: 44/44 passed. CPU-only Debug APK assembly and Release Kotlin compilation succeeded.

### Still open

- The sandbox has no 6 GB Android image. The 4.01 GB emulator is a stricter memory-pressure exercise, not an exact realme C71 simulation.
- The realme C71 has not been attached. Its model loading, end-to-end user interface, speed, thermals, and sustained inference still require device validation.
- The CPU-only translated emulator is very slow: the four-frame clip took about 310 seconds. Do not treat this as a phone performance estimate; measure on the target ARM handset and use the existing Fast video tracking control where the motion/quality trade-off is acceptable.
- Camera/live and batch UI workflows need dedicated device regression. The proprietary QNN build remains SDK-gated; the verified build is CPU-only NCNN.
> **Execution authority:** The active, source-verified implementation sequence is now [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md). This roadmap remains long-range project context; where priorities conflict, the implementation plan and the user's main-only instruction take precedence.

### Current assignment for the next implementation session

Continue from current main and follow IMPLEMENTATION_PLAN.md. The immediate work is M1 deterministic face assignment and M2 video hard-stop cancellation. The latest execution ledger identifies completed code, open work, test evidence and device-only acceptance. Do not restart source recovery or the old content-classification pass unless a fresh audit proves it is still needed.

### Required phase report

For every phase, report:

```text
PHASE:
OBJECTIVE:
FILES INSPECTED:
FILES MODIFIED:
FILES CREATED:
FILES REMOVED:
DEPENDENCIES CHANGED:
IMPLEMENTATION DETAILS:
BUILD COMMAND:
BUILD RESULT:
TESTS PERFORMED:
TEST RESULTS:
KNOWN ISSUES:
GIT COMMIT:
NEXT PHASE:
```

## 11. Documentation status

### Present

- `README.md`
- `docs/DEVELOPMENT_ROADMAP.md`
- `docs/SOURCE_INVENTORY.md`
- `docs/UPSTREAM_SOURCE.md`
- `docs/BUILD_INSTRUCTIONS.md`
- `docs/CONTENT_GATE_REMOVAL.md`
- `docs/LICENSE_AUDIT.md`
- `docs/CHANGELOG.md`
- `docs/ESCALATION_PROTOCOL.md`
- `work/android/BUILDING.md`

### Planned after baseline build

- `docs/PROJECT_OVERVIEW.md`
- `docs/ARCHITECTURE.md`
- `docs/MODEL_MANAGEMENT.md`
- `docs/TESTING_STRATEGY.md`
- `docs/PERFORMANCE_REPORT.md`
- `docs/TROUBLESHOOTING.md`

Do not fill these with assumed results. Architecture, testing, and performance documentation
must be grounded in the actual source and measured build/device runs.


## 12. Required BFS Best Face Swap integration — optional hosted image route implemented; offline path open

BFS is an optional additional face-swap route. The current on-device Hyperswap path remains
available and unchanged.

### Candidate source and model contract

- Candidate adapter source: `Alissonerdx/BFS-Best-Face-Swap`. The hosted demo's workflow is
  `bfs_head_v1_qwen_2.1`, paired with Qwen Image 2.1 and optionally the Viggle turbo LoRA.
  The adapter, matching base model, and license terms must be considered together.
- BFS is a Diffusers LoRA adapter, not a standalone ncnn graph. The hosted Space documents
  image 1 as target/body and image 2 as reference face; reversing these inputs breaks the
  intended operation.

### Current integration status

- The Swap screen offers **BFS online (optional)** for still photos. It uploads the chosen
  source face and target only after explicit confirmation, runs the public
  `hugging-apps/bfs-best-face-swap` Gradio `/face_swap` endpoint, downloads the result,
  displays it, and reuses the existing Save action.
- The Space's live revision was checked at SHA
  `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`. Its upload, inference job, and result flow
  completed against the published example photos and in the Android 15 emulator.
- Rechecked the live Space on 2026-12-01: the public Space API reports revision `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`, and Gradio `/config` still exposes the nine `face_swap` inputs in the order used by the Android client. The live `app.py` contract confirms argument 1 is `reference_face` (mapped to `<image2>`) and argument 2 is `target_image` (mapped to `<image1>`); the Android payload order is correct. This was a schema/source check only, with no user image uploaded.
- The hosted path is image-only and requires network access. The public Space can change
  independently, has its own availability and quotas, and processes uploaded photos on
  Hugging Face. The app warns that the Qwen base model has non-commercial terms before
  upload; users must have permission to use selected images.
- The Gradio event stream is capped at 2 MiB of raw bytes before line buffering; returned event IDs are validated before being appended to the endpoint path; JSON response reads observe cancellation; and redirects are disabled on all Gradio HTTP connections. Five additional regression checks cover the new service-contract preflight: before creating temporary upload copies or transmitting either photo, the app fetches `/config` (bounded to 1 MiB) and checks the expected Space ID, `/gradio_api` prefix, exactly one `face_swap` dependency, nine ordered input types/labels, two output types, and the submitted base-model/resolution choices. A live `/config` check on 2026-12-01 matched all these expectations (Gradio 6.28.0); no user photos were uploaded for this check. The full Python suite passes 34/34, Gradle test lifecycle and Kotlin Debug/Release compilation pass, and a fresh CPU-only APK assembles, installs and launches on an Android 15 Pixel 9 emulator with `libffnative.so` loaded. This verifies contract detection, packaging and launch, not a new live inference request or target-handset behavior.
- The client streams source and upload files with a 40 MB per-image bound and cancellation
  checks, caps result-image and JSON response reads, restricts returned result URLs to HTTPS
  on the configured Space host, and disconnects HTTP connections on every exit path. The
  additional `/config` preflight fails closed on identity/schema drift before reading either
  photo. Source-regression checks cover both transport safeguards and the preflight boundary.
  These checks do not replace a live inference request or target Android device test.
- Existing FaceFusion Mobile ncnn models remain intact and are not relabeled: local
  Hyperswap stays the default on-device path. No existing weights were removed or replaced.
- Local/offline BFS, video, batch, and live BFS remain open.

### Remaining work

1. An app-side fail-closed schema preflight is implemented and was matched against the live `/config` on 2026-12-01. An immutable Space revision pin or controlled proxy is still required before release because the public service implementation can change while preserving a similar schema.
2. Add a repeatable image regression test using consented inputs, checking image decode,
   dimensions, and saved output.
3. Prove a specific BFS adapter/base/runtime on the 6 GB CPU-only target. Measure model
   bytes, peak memory, load and inference time, CPU use, and thermal behavior. Do not call
   hosted inference offline support.
4. Consider video, batch, or live extensions only after cost, privacy, latency, frame-time,
   and memory behavior are measured.

**Hosted image milestone:** previously exercised on Android 15 with a successful BFS request, result review, and gallery save. Transport safety hardening and a fail-closed live-schema preflight are now implemented; the updated app builds and launches on Android 15. The 2026-12-01 public `/config` compatibility check is a metadata/schema test only, not an image inference run. Immutable service revision pinning/proxying, a repeatable consented-image regression, updated end-to-end BFS inference, target-device validation, and local/offline BFS remain OPEN.

## Validation update (2026-12-03)

### Verified on the available Android sandbox

- Four required NCNN CPU model pairs were downloaded through the app's own model manager and loaded by the ARM64 native library.
- A still-image swap completed through NativePipe.processFrame on Android 15 / 4.01 GB emulator RAM. The output PNG was saved and reopened. Face-embedding cosine was 0.8226 to the requested source versus 0.0651 to the original target, exceeding the diagnostic 0.05 identity margin.
- The normal VideoSwapper path completed a 2-second / four-frame H.264 clip. The resulting MP4 reports 320 x 400, 2 fps, 4 frames and decodes without errors.
- Peak app PSS was approximately 1.98 GB during native inference and fell to about 118-127 MB after the native pipeline released its working memory.
- Python regression tests: 44/44 passed. CPU-only Debug APK assembly and Release Kotlin compilation succeeded.

### Still open

- The sandbox has no 6 GB Android image. The 4.01 GB emulator is a stricter memory-pressure exercise, not an exact realme C71 simulation.
- The realme C71 has not been attached. Its model loading, end-to-end user interface, speed, thermals, and sustained inference still require device validation.
- The CPU-only translated emulator is very slow: the four-frame clip took about 310 seconds. Do not treat this as a phone performance estimate; measure on the target ARM handset and use the existing Fast video tracking control where the motion/quality trade-off is acceptable.
- Camera/live and batch UI workflows need dedicated device regression. The proprietary QNN build remains SDK-gated; the verified build is CPU-only NCNN.


## 2026-12-31 — multi-face skip, video delivery and workflow agent work

- PR #2 adds partial multi-face assignment: missing face assignments explicitly mean SKIP/no-swap, while explicit Keep Original and mapped sources remain supported. Live's legacy default-source brush behavior is kept separate.
- A local deterministic VideoJobAgent now coordinates job enqueue, rendering, MP4 validation, MediaStore delivery, persistence and delivery retry.
- Video job output is intended to appear in Movies/Potara Face Fission; the job manifest stores its MediaStore URI. Delivery failures preserve the private render and offer Retry Save.
- Added image quality acceptance metrics; no perceptual-quality claim or global tuning change is made before representative fixtures and target-device comparison.
- Candidate build identity is 0.9.59-dev / versionCode 137. PR CI and realme RMX5303 acceptance remain pending.
