# Potara Face Fission
## Development Roadmap & AI Handover

**Destination:** https://github.com/samredwings/Potara_Face_Fission  
**Upstream reference:** https://github.com/AbrahamPaulJ/facefusion-mobile  
**Additional source snapshot:** Dropbox `/faceswap`  
**Platform:** Android | **Stack:** Kotlin, JNI, C++, Gradle, Android NDK  
**Status:** Planning and partial source audit only. This document does not claim that the upstream project has been imported or that code changes have been made.

## 1. Project objective

Build a complete, reproducible Android face-swapping application based on the original FaceFusion Mobile project. Preserve face detection and face-swapping functionality, audit and simplify the processing architecture, remove the obsolete NSFW/content-classification dependency from the core processing path, and document the project so another AI agent or developer can continue independently.

### Priorities

| Priority | Work |
|---|---|
| P0 | Import complete upstream source; establish baseline build; audit and remove content-classification dependency without breaking face detection/swapping |
| P1 | Reliable model management; image and video regression testing; Kotlin/JNI/native integration |
| P2 | Live processing validation; memory/performance optimization; UI improvements; release preparation |

## 2. Verified starting point and cautions

The destination repository was checked during preparation and was empty, with default branch `main`. The connected GitHub account had push/admin permissions. No upstream clone, source import, or code modification has been confirmed.

The Dropbox `/faceswap` snapshot was previously reported to contain these files: `MainActivity.kt`, `ffjni.cpp`, `ffpipe.h`, `ffpipe.cpp`, `ApiServer.kt`, `NativePipe.kt`, `PreviewEngine.kt`, `LiveEngine.kt`, `ModelPaths.kt`, `ModelDownload.kt`, `ModelDownload_1.kt`, two `ContentGate` variants, and multiple `strings*.xml` files. It is a partial collection, not a verified complete Android project. Compare it against upstream before copying anything.

Previous source inspection suggested:
- Kotlin content-gate code may be disabled or inconsistent.
- Native C++ initialization still appears to require an NSFW-related model.
- A native content-verdict check may still gate swapping.
- Duplicate ContentGate implementations and unresolved/missing constants may exist.
- Model download and inventory code may still reference classification models.

These are audit leads, not a substitute for rechecking the complete current source.

## 3. Repository recovery and source control

First inspect the repository and upstream default branch. Then clone upstream locally and configure remotes:

```bash
git clone https://github.com/AbrahamPaulJ/facefusion-mobile.git
cd facefusion-mobile
git remote rename origin upstream
git remote add origin https://github.com/samredwings/Potara_Face_Fission.git
git remote show upstream
git branch -a
```

Push the upstream default branch to the destination's `main` only after confirming the branch name and that the destination is still empty. If the upstream branch is `main`:

```bash
git push -u origin main
```

Do not force-push. If either repository has acquired commits, inspect and reconcile history first. Record the upstream commit SHA and create a baseline tag. Keep `upstream` as the original reference and `origin` as the user's project.

Suggested branches:
- `main`: stable verified code.
- `develop`: integration branch.
- `feature/remove-content-gate`
- `feature/model-management`
- `feature/image-pipeline`
- `feature/video-pipeline`
- `feature/performance`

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
- No stale or duplicate ContentGate references remain.
- Face detection and swapping still work.
- Native initialization reports missing *required* models accurately.
- Kotlin compilation, native compilation, and regression tests pass.

## 6. Phased roadmap

### Phase 0: Source recovery
- Import the complete upstream repository.
- Preserve upstream remote and record commit SHA.
- Compare Dropbox snapshot with upstream.
- Inventory modules, native code, resources, models, and licenses.
**Exit:** clean checkout of destination contains complete upstream project.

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
Profile model load time, RAM, native allocations, bitmap/frame buffers, threading, JNI lifetimes, CPU/GPU paths, thermal throttling, and long-running sessions. Measure before optimizing. Do not assume all models can remain resident in memory.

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

Include the user's Redmi Note 14 C 5G with 4 GB RAM as an initial target device, but do not assume it is the only supported device. Record Android version, ABI, available RAM, model sizes, peak memory, processing time, thermal behavior, and failure conditions. Set realistic device requirements based on measurements.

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

Before coding, deliver:
- Project/module inventory.
- Build/toolchain report.
- Kotlin-to-JNI-to-C++ dependency map.
- Dropbox-vs-upstream file comparison.
- Complete content-classification reference audit.
- License/model inventory.

Then follow Phases 0–9 in order. Do not begin broad refactoring until the baseline is understood.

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

## 11. Required documentation in the repository

Create and maintain:

```text
docs/
  PROJECT_OVERVIEW.md
  DEVELOPMENT_ROADMAP.md
  ARCHITECTURE.md
  SOURCE_INVENTORY.md
  BUILD_INSTRUCTIONS.md
  MODEL_MANAGEMENT.md
  CONTENT_GATE_REMOVAL.md
  TESTING_STRATEGY.md
  PERFORMANCE_REPORT.md
  LICENSE_AUDIT.md
  CHANGELOG.md
  TROUBLESHOOTING.md
```

The root README should link to these documents and explain project purpose, features, Android requirements, build steps, model setup, installation, limitations, license, and attribution.

## 12. Definition of done

The project is complete when:
1. Destination repository contains a complete, reproducible Android source project.
2. Original upstream is retained as a remote/reference.
3. Clean build succeeds.
4. Face detection and face swapping work.
5. Core processing does not require content-classification models.
6. Model downloads and initialization are reliable.
7. Image and video workflows are tested; live processing is tested where supported.
8. Performance limits and supported devices are documented.
9. Source and model licensing is reviewed.
10. Another developer/AI can clone, build, test, and continue using repository documentation alone.

**Final instruction:** This roadmap describes the intended destination, not completed implementation. Verify every assumption against the actual repository before changing code.
