# Potara Face Fission
## Development Roadmap & AI Handover

**Destination:** https://github.com/samredwings/Potara_Face_Fission  
**Upstream reference:** https://github.com/AbrahamPaulJ/facefusion-mobile  
**Additional source snapshot:** Dropbox `/faceswap`  
**Platform:** Android | **Stack:** Kotlin, JNI, C++, Gradle, Android NDK  
**Status:** The Android project source is imported under `work/android/`. Classifier call-site cleanup is applied; Python regression checks and Kotlin Debug/Release compilation pass on a remote JDK 17 host. Full native/APK and device verification remain blocked by the missing QAIRT/QNN SDK and Android CMake 3.22.1.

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

A remote Android host now verifies Gradle configuration, Debug/Release Kotlin compilation,
and the four source-regression checks. Full native/APK assembly and device regression remain
open: the host has no Qualcomm QAIRT/QNN SDK (`QnnBackend.h`) and no Android CMake 3.22.1.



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

### Current verified phase status
- **Phase 0, source recovery:** complete in the current source tree.
- **Phase 1, baseline build:** a remote Linux build host now has JDK 17.0.21.1, Android SDK platforms 35/36, build tools 34.0.0, NDK 27.2.12479018, and Gradle 8.13. Gradle project configuration, Debug/Release Kotlin compilation, and the Gradle test lifecycle pass when the proprietary QNN staging task is excluded. The full `assembleDebug` attempt stops at `:app:qnnStage`: QAIRT/QNN headers are absent (`QnnBackend.h`); Android CMake 3.22.1 is also absent. The original local container remains unprovisioned. Exact commands and output are in `BUILD_INSTRUCTIONS.md`.
- **Phase 2, classifier removal:** native/model/download removal is applied; no active `ContentGate` processing calls remain in `MainActivity` or `ApiServer`, and `PreviewEngine` no longer accepts a classifier callback. Four Python source-regression tests pass and Kotlin Debug/Release compilation passes. Native compile, APK assembly, and device workflow tests remain open because of the Phase 1 toolchain blockers.
- **Phase 3, model management:** download lifecycle hardening is committed: manifest connection/read timeouts, early-cancel preservation, atomic replacement after checksum verification, and a single-flight service-start guard. Integration and device validation remain open.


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


## 12. Required BFS Best Face Swap integration — NOT IMPLEMENTED

This is a user-requested product requirement and a separate model-integration track. It was
missing from the earlier roadmap and must not be treated as satisfied by the existing
Hugging Face downloader or by the Hyperswap CPU backend.

### Candidate source and model contract

- Candidate Hugging Face collection identified during the current audit:
  `Alissonerdx/BFS-Best-Face-Swap`. Confirm the exact repository and variant against the
  user's original reference before pinning a production dependency. Do not silently use a
  mirror, clone, or a different BFS variant.
- BFS is a family of LoRA adapters, not a standalone `.onnx` or ncnn face-swap graph. The
  collection includes variants for Qwen Image 2.1, Qwen Image Edit 2509/2511, and Flux 2
  Klein. Each adapter must be paired with its matching base model and its documented image
  order, prompt, and workflow.
- The selected adapter, base model, tokenizer/text encoder, VAE, inference runtime,
  quantization, and licensing terms must be inventoried as one deployable pipeline.

### Current integration gap

- `ModelDownload.kt` currently downloads from
  `AbrahamPJ/facefusion-mobile-models`, which is the FaceFusion Mobile converted-model pack.
  It is not the BFS repository.
- The current native ncnn resolver accepts named model graphs as `.ncnn.param` and
  `.ncnn.bin` pairs (YOLOFace, FAN2D, ArcFace, Hyperswap, and optional GPEN). It contains no
  BFS, Qwen, Diffusers, or Safetensors execution path.
- Therefore BFS is NOT present in the app's model inventory, downloader, native backend,
  model picker, or tested APK. The current Hyperswap CPU build is a different model and
  does not meet this requirement.

### Feasibility gate — do not promise local support before measurement

The target device is a 6 GB RAM-class, CPU-only Android phone. The BFS collection's Qwen
Image 2.1 route uses a 7B-parameter image-generation component; the Qwen Image Edit 2511
base is listed as 20B parameters. These are generative image-editing pipelines, not the
small feed-forward swapper graphs used by the existing app. A LoRA file alone is not enough
to run them. Local support requires a compatible Android inference runtime, quantized
weights, memory planning for every pipeline component and intermediate tensor, and a real
target-device load/inference benchmark. The 20B route must not be represented as suitable
for this device class.

Evaluate two paths without silently changing the product requirement:
1. **On-device path:** prove that a specific BFS variant and matching base pipeline can
   load and produce a result on the target CPU-only handset within measured RAM, storage,
   latency, and thermal limits. If it cannot, record the measured blocker rather than
   downgrading to Hyperswap and calling it BFS.
2. **Hosted inference path:** evaluate a separate authenticated GPU inference service only
   as an explicit alternative. Document network dependency, image upload/privacy handling,
   operating cost, retention, and failure behavior. This is not equivalent to offline
   on-device processing and must not replace that requirement without approval.

### Implementation sequence and acceptance criteria

1. Pin the intended BFS repository, adapter revision, variant, matching base model, and
   licenses.
2. Build a minimal reference inference proof using the exact adapter and documented
   workflow; verify source/target image order and output quality.
3. Run the on-device feasibility spike first against the 6 GB CPU-only target. Record
   model bytes, peak resident memory, load time, inference time, CPU thread use, and thermal
   behavior. Separately estimate and document any hosted alternative.
4. Select and implement the runtime only after the feasibility result. Keep the existing
   Hyperswap path intact as a separate backend.
5. Add explicit BFS model status/download or hosted-service status, version/checksum
   validation, progress, cancellation, and actionable errors. Never label an adapter as
   ready when its base model or required pipeline components are missing.
6. Add a BFS-specific image regression test with consented inputs. Extend to video, batch,
   and live workflows only after frame-time and memory measurements support them.

**Exit:** the app can select BFS as a distinct model path and successfully produce a
verified face-swap result through the chosen runtime on the supported deployment target;
model and base-model licensing, resource limits, and online/offline behavior are documented.
Until then this phase remains OPEN and BFS remains NOT INTEGRATED.
