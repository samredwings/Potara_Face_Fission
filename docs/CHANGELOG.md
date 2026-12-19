 118 MB.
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

