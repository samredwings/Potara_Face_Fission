## 2026-12-15 — current main status and requested feature reconciliation

**Baseline:** `main` at `b144918feea6d15412f7c1cedae77f5bae7d1c4a`. Android CI, CPU ARM64 APK and Vulkan ARM64 APK workflows succeeded for this commit. See the [Android CI run](https://github.com/samredwings/Potara_Face_Fission/actions/runs/49536409641), [CPU ARM64 APK run](https://github.com/samredwings/Potara_Face_Fission/actions/runs/49536409532) and [Vulkan ARM64 APK run](https://github.com/samredwings/Potara_Face_Fission/actions/runs/49536409517). The test strategy records 154 Python regressions and 68 Kotlin/Robolectric tests; physical target-device acceptance remains separate.

### Already implemented or present in part

- **Multi-face tracking:** current `ffpipe.cpp` uses `needsFreshDetection` to force fresh detection for all-face, reference, assignment and explicit lip-reference workflows. The current source regression is in `work/android/tests/test_track_embedding_cache.py`. The two December 15 attached patches are not pending patches: the broad patch's substantive behavior is present, and the narrow `allowSingleFaceTrack` variant is superseded by the current `needsFreshDetection` implementation.
- **Image and video pipelines:** still-image processing, video decode/swap/encode, trim, progress reporting, and save/export paths already exist. The implementation plan is about making video lifecycle/recovery reliable, not creating the face-swap pipeline again.
- **Live:** the Live camera screen/path is present and enabled in the stable package (`showLive = true`). Physical-device Live validation is still required.
- **Batch service:** `BatchService` owns the batch coroutine in its service scope. It supplies an ongoing notification with progress and Pause/Resume/Cancel actions. `VideoSwapper` supports frame-boundary cancellation/pause callbacks.
- **Batch persistence:** `BatchJobStore` writes an atomic manifest with queued item URIs, item state, progress, output metadata and source/voice/lip/assignment settings. Completed clips can be preserved when a queue is recovered.
- **Preview UI:** the draggable before/after comparison slider, seek and trim controls already exist. The preview frame-delivery bug is still open: during conversion, `VideoSwapper.onFrame` receives the post-native buffer, while the original preview is not updated from a matching pre-native frame.
- **Saved faces:** saved-face state and a picker/popup already exist. They should be migrated/reused by the unified Library, not replaced.
- **Feature availability:** some model/backend-dependent optional controls already avoid exposing a download when no model file is published for that backend. This needs a complete and consistent audit for the three-workflow scope.

### Confirmed gaps from current source

- **Single-video background conversion:** `MainActivity` still launches the single-video worker from `lifecycleScope`; `onStop` requests cancellation. Minimizing/leaving the Activity therefore does not meet the requested auto-background behavior.
- **Service ownership:** batch service work is transferred through an in-memory closure that bridges into Activity callbacks. It is not yet a durable job-ID worker that can reconstruct itself after process death.
- **Notifications:** the batch service removes its ongoing notification on exit but does not issue distinct completion/failure notifications. Single-video conversion does not yet use the same foreground notification path.
- **Segment checkpoints:** current persisted frame progress is diagnostic progress, not a finalized output checkpoint. The interrupted current clip restarts from the beginning. Independently finalized, validated video segments and timestamp-aware remux are still required.
- **Pause/resume coverage:** batch has pause/resume; single-video does not yet share that job control.
- **Library/About:** no unified Images/Videos/Faces/Jobs Library destination exists. The Settings/About Support section still contains Buy Me a Coffee and other-project promotion.
- **Launcher icon:** manifest still declares fixed `ic_launcher` and `ic_launcher_round` resources on the application/MainActivity path. No selectable `activity-alias` launcher entries exist.
- **Feature scope:** the requested stable product scope is Image Swap, Video Swap and Live. Unsupported optional processors/experimental controls should be hidden or disabled with accurate backend/model prerequisites; Settings and the Library remain support surfaces.

### Next implementation order

Follow [`IMPLEMENTATION_PLAN.md`](IMPLEMENTATION_PLAN.md): (1) durable service-owned single/batch job runner and Android media-processing foreground-service contract; (2) common Pause/Resume/Cancel plus terminal notifications; (3) finalized segment checkpoints and relaunch recovery; (4) synchronized original/result frame-pair callbacks; (5) Library and About cleanup; (6) selectable launcher aliases; (7) availability gating; (8) physical-device acceptance. Do not reapply the superseded multi-face patches.

## 2026-12-12 — audit remediation status

The December 12 source audit findings have now been addressed in the current worktree: native I420/plane/JNI dimensions and model-output bounds; exception-safe VideoSwapper media ownership; PCM memory/duration budget; bounded API request workers/header deadline; Android 15 dataSync timeout cancellation; APK-pinned model-manifest digest; hosted BFS mode/payload/image parity; and release R8/native-symbol settings. The official BFS integration now exposes Turbo and Base, all supported resolution/steps/LoRA/seed/prompt controls and records the actual seed returned by the Space. The ordinary video, live recorder and photo-video encoder paths all enforce even 4:2:0 dimensions.

Latest validation is recorded in `CHANGELOG.md` and `TESTING_STRATEGY.md`: Python/Robolectric tests, lint, Release Kotlin compile, R8/resource shrink, ARM64 native compile-only and native buffer boundary checks. The staged Android NCNN archive and proprietary Qualcomm QAIRT/QNN SDK are not present in this workspace; a complete backend-enabled APK, physical realme C71 inference, QNN/HTP behavior, on-device memory/thermal and output-quality measurements remain open and must not be inferred from host/emulator compilation.

# Potara Upgrade Execution Log

**Updated:** 2026-12-08  
**Working branch:** \`main\`  
**Starting revision for this slice:** \`3ce9f492de6537381c30270b5c5f1843bd591127\`

This log records implementation and verification evidence for [the upgrade blueprint](UPGRADE_BLUEPRINT.md). It distinguishes compile/package checks from actual face inference.

## Completed in this slice

### Native graph ownership and repeat initialization

The pipeline owns ten independently opened graph handles: detector, FAN, FAN685, ArcFace, swapper, lip sync, enhancer, and the three LivePortrait graphs. They are now released by \`Pipeline::Impl::~Impl()\`.

This is intentionally an ownership fix, not just an expanded outer destructor. \`Pipeline::init()\` replaces \`p_\` with \`p_.reset(new Impl())\`; ownership in \`Impl\` means that the previous ten graph handles are released both when the whole pipeline is destroyed and when the same \`Pipeline\` object is initialized again. The outer \`Pipeline\` destructor is defaulted, avoiding a second release path.

Regression coverage in \`work/android/tests/test_pipeline_lifecycle.py\` checks that all ten handles are released from the \`Impl\` owner and that \`init()\` replaces the old owner. A separate destructor loop is not maintained.

### Regression suite maintenance

Two older branding assertions were stale relative to the current application resources. The current \`versionCode\` is 120, and the manifest points to adaptive mipmap launcher icons whose foreground references \`@drawable/ic_potara_mark\`. The tests now assert that real resource chain rather than an obsolete direct drawable manifest reference. No app branding behavior was changed.

## Verification evidence

| Check | Result | Scope / limitation |
|---|---|---|
| Native graph lifecycle regression | 2/2 passed | Static source contract for ten graph handles and re-init owner |
| PipeGuard / session lifecycle regression | 13/13 passed | Preview, live/player startup, stop/drain, runtime settings, probe and intent ownership |
| Full Python source regression suite | 82/82 passed | \`python3 -m unittest discover -s work/android/tests -p 'test_*.py' -v\` |
| Kotlin/JUnit/Robolectric | 18/18 passed | \`:app:testDebugUnitTest -x qnnStage --no-daemon\`; 18 cases in Gradle XML |
| Host C++ syntax check | Passed | \`c++ -std=c++17 -fsyntax-only .../ffpipe.cpp\`; this is syntax validation, not an Android ABI build |
| Android ARM64 CPU-only Debug APK | \`BUILD SUCCESSFUL\` | Pinned NCNN \`e8a008917ed6e477b14abf48ccb3a95fe6a778f6\`, \`NCNN_OPENMP=ON\`, \`NCNN_VULKAN=OFF\`, \`FF_QNN=OFF\`, \`FF_NCNN=ON\` |
| APK SHA-256 | \`1fa252d4641d29e34b55ea1efeddd8267fd16a82a86447d5c05bbaa56177374b\` | \`potara-face-fission-0.9.42-debug.apk\` |
| Packaged native dependencies | Verified | \`libffnative.so\` is arm64-v8a; no QNN or Vulkan shared library dependencies in the APK |
| Android 15 Pixel 9 emulator install/launch | Passed | Fresh install, app launch and live runtime-settings intent; process remained alive with no fatal/JNI errors |
| Forced ncnn CPU self-test | JNI/backend init reached | Reported \`backend: ncnn (forced)\`, Vulkan unavailable, CPU pin; model open then failed because the emulator had no \`yoloface_8n_b1.ncnn.param\` file installed |

The forced self-test deliberately did not download models or upload/process user images. It verifies that the APK can enter the JNI native path and select/init the CPU NCNN backend; it does **not** verify graph inference or output quality.

## Existing mechanisms found during audit

The native pipeline already has cumulative per-stage timing counters, \`Pipeline::resetStats()\`, JNI \`NativePipe.stageMillis()\`, and run logging in the video/live paths. Avoid adding a duplicate timer set. The remaining diagnostics work in UPG-004 is to consolidate backend/model/load/error state into a useful snapshot and make repeatable benchmark capture easier.

The hosted BFS path also already releases the local native pipeline before upload, with Python source regression coverage. What remains is physical-device measurement of memory overlap/survivability during the complete workflow.

## Still open

1. **UPG-001 / UPG-005 — Real-device baseline:** no realme C71 is attached to this build host. Measure repeated PSS/RSS high-water, model-load time, stage latency, thermal state, and process survival on the actual 6 GB target with the core model files installed.
2. **UPG-002 — Broader lifecycle audit:** the concrete repeated-init / ten-handle ownership defect is fixed. Continue auditing preview, video, live, API and hosted transitions for retained buffers, concurrent access and cleanup ordering; do not claim the whole lifecycle audit complete yet.
3. **UPG-003 — Hosted/local transition:** existing release-before-upload code and regression pass. Still validate actual memory drop and hosted-to-local behavior on the target phone.
4. **UPG-004 — Diagnostics:** stage counters already exist. Add a unified, privacy-safe runtime snapshot and benchmark report without logging images, embeddings or secrets.
5. **UPG-006/007/008 — Model experiments:** PFLD, SCRFD and UltraFace remain experimental candidates only. Do not replace FAN/YOLOFace before five-point/68-point geometry, model weights, licences, quality and resource use are validated.
6. **QNN validation:** this CPU-only build does not include QNN. A QNN/HTP build still requires the proprietary QAIRT SDK and a Qualcomm device.

## Next implementation order

Continue with the full native lifecycle map and diagnostic snapshot, then capture the target-device low-memory baseline. Keep the existing model chain as the reference until measured results justify a candidate-model experiment.


## Second implementation slice — shared pipeline permit and teardown

The native pipeline is a process-global JNI object. This slice closes several paths that could leak its semaphore permit, mutate runtime globals while another feature owns the pipeline, or free a graph while a player thread is still executing.

### Permit acquisition and ownership transfer

- **Preview refresh:** the `try/finally` now begins immediately after the preview permit is acquired. Cache invalidation, native option changes, suspendable voice decoding and frame work are all inside the protected region, so cancellation during voice decode cannot strand the permit.
- **Live-camera startup:** setup is protected from the moment the permit is acquired. Before the camera pump takes ownership, any error or cancellation releases the native pipeline and permit. After startup succeeds, the pump/`stopLive` path owns release.
- **Video-player startup:** uses the same explicit ownership transfer. If setup fails or is cancelled after a decode thread was created, the player is drained from a non-cancellable worker before the native graph and permit are released.
- **Player shutdown:** the former 1.5-second bounded join was not proof that `processFrame` had stopped. `LivePlayer.stop()` now waits until the pump thread actually exits before returning. `stopPlayer()` performs that drain off the UI/lifecycle scope and releases `NativePipe` before returning the permit. Activity destruction no longer directly stops/frees a player-owned pipeline or another active API/live owner.
- **Preview invalidation:** `PreviewEngine.invalidate()` and `release()` accept an explicit `releaseNative` flag. Call sites that do not own `PipeGuard` can clear preview cache state without freeing the global native pipeline; the actual release happens under the permit.

### Runtime settings, probes and startup

- Backend, NCNN unit and low-memory changes now acquire `PipeGuard` off the UI thread before releasing the native pipeline or changing process-global runtime policy.
- Device/FP16 probes are serialized with model loading. The scripted self-test now owns the same permit until native teardown.
- `ModelPaths.apply()` tracks the applied runtime configuration and skips native reconfiguration/cache invalidation when preferences are unchanged. This prevents an Activity recreation from needlessly resetting runtime globals while the API service keeps the process alive.
- Cold model-presence and tier-chain reads are serialized and dispatched off the main thread. The manifest tier probe releases the permit before the network request begins.
- Backend/unit/low-memory launch extras are consumed after persistence. Live `onNewIntent` updates route through the same guarded settings handlers, so an old launch intent cannot replay a stale runtime preference on Activity recreation.

## Latest verification

| Check | Result | Scope / limitation |
|---|---|---|
| Full Python source regression suite | **82/82 passed** | Includes 13 new PipeGuard/session lifecycle assertions |
| Kotlin/JUnit/Robolectric | **18/18 passed** | `:app:testDebugUnitTest -x qnnStage --no-daemon` |
| Android ARM64 CPU-only Debug APK | **BUILD SUCCESSFUL** | Existing pinned NCNN CPU/OpenMP archive; QNN and Vulkan intentionally disabled for this package |
| APK SHA-256 | `727518000adc0dfe720f540d62432b2f369e378062df47cc9666aaa59ca33230` | `potara-face-fission-0.9.42-debug.apk`, approximately 41 MB |
| Android 15 Pixel 9 emulator | **Passed** | Fresh install/launch and live runtime settings intent; process remained alive, no fatal exception or JNI linkage errors |
| Forced NCNN CPU self-test | **Backend reached; model open intentionally incomplete** | Reported `backend: ncnn (forced)`, Vulkan unavailable, CPU pin; no detector weight file was installed on the emulator, so no graph inference was attempted |

The emulator test proves packaging, JNI/backend selection and startup survivability for the CPU-only NCNN build. It does **not** prove face detection/swap quality, sustained thermal performance or memory headroom on the target phone.

## Updated next actions

1. **UPG-001 / UPG-005 remain P0:** collect three or more repeated PSS/RSS, latency, thermal and process-survival measurements on the physical realme C71 with the actual model set installed. The Pixel emulator is not a substitute.
2. **UPG-002 remains partially open:** the specific graph-handle, preview permit, live/player startup, player-drain, settings/probe and Activity teardown hazards in this slice are addressed. Continue checking all API, cancellation, background and process-death transitions on the handset before calling the lifecycle audit complete.
3. **UPG-003:** hosted BFS already releases local native resources before upload and the source regression still passes; measure the actual memory drop and reverse hosted-to-local transition on the C71.
4. **UPG-004:** reuse the existing native stage timers. Build a unified, privacy-safe runtime snapshot and benchmark capture rather than duplicating stage counters.
5. **UPG-006/007/008:** keep PFLD, SCRFD and UltraFace experimental until the physical-device baseline, landmark/detection contracts, weights provenance and licensing are confirmed.
6. **QNN remains unverified in this workspace:** no proprietary QAIRT SDK or Qualcomm HTP device was available for this CPU-only build.

## Third implementation slice — CPU video workload, foreground lifetime and crash diagnostics

### CPU workload controls

- Added an opt-in Fast mobile preset to the existing Output settings accordion. It selects model-native 256px pixel boost, caps output at 720p and 15 fps, enables the existing four-frame detector tracking, and disables face enhancement. Existing stricter user-selected size/FPS caps are preserved; still-image settings are untouched.
- This specifically addresses the supplied `boost 1024x1024` log: pixel boost 4 executes 16 HyperSwap graph passes per selected face. The native 256px setting executes one pass per face. The 30-to-15 fps cap halves the number of frames reaching inference, while the 720p cap reduces full-frame detector and paste-back work before inference.
- The preset is an explicit trade-off, not a promise of a particular runtime: 256px may look softer than 512px/1024px, and 15 fps has less motion fluidity than 30 fps.

### Foreground-only single video export

- Single-clip export now sets a foreground-owned activity flag. `onStop()` requests cancellation on every Activity stop, including configuration changes. VideoSwapper checks between frames, so a synchronous native frame is not interrupted; it finishes that frame and then finalises the frames already encoded into a partial MP4.
- Native teardown, `PipeGuard.release()`, activity busy state and the video flag are now protected by `try/finally`, including coroutine cancellation after the semaphore is acquired.

### Durable diagnostics

- `BugReport` stores a bounded 48 KiB last-run log in app-private files. New runs replace the old log; append failures are isolated from processing; oversized logs retain recent complete lines.
- Every five seconds of progress (and at completion), the video path persists frame count, elapsed time, average FPS, ETA, the existing native per-stage timing snapshot, and process PSS/available/total memory. It does not record images, embeddings, user media or secrets.
- Bug reports fall back to the saved run log when the Activity's in-memory log is empty after recreation/restart. Historical `ApplicationExitInfo` continues to supply crash reason and exit PSS/RSS.

### Verification and remaining evidence

| Check | Result | Limitation |
|---|---|---|
| Python regressions | **87/87 passed** | Includes foreground cancellation and durable diagnostic source contracts |
| Kotlin/JUnit/Robolectric | **23/23 passed** | Includes fast-preset bounds, durable run-log recovery and log-size cap |
| Android ARM64 CPU-only Debug APK | **BUILD SUCCESSFUL** | NCNN pinned CPU build; QNN and Vulkan disabled |
| Physical realme C71 benchmark | **Not run here** | Must compare full-quality vs Fast mobile preset on the supplied clip; capture actual elapsed time, stage ms/frame, PSS/RSS and thermal state |
| Output-quality evaluation | **Pending** | The report includes no exported result frame, so source likeness/alignment/blending cannot yet be measured |

## 2026-12-15 — Agent 1 JNI supplement integrated

The JNI exception-safety supplement delivered in Potara_Face_Fission_Agent_1_Audited_Source.zip has been applied to the current main source. ffjni.cpp centralizes checked array-length reads, verifies JNI array writes and reports/clears pending write exceptions, checks optional JNI array lengths, removes redundant unchecked BGR length reads, and bounds the lip-reference n × 512 calculation before allocation. The existing test_jni_exception_guard.py now contains the corresponding regressions.

Local verification: 173/173 Python tests and both native host boundary executables passed; git diff --check passed. Local Gradle/Android native build could not run because the Gradle wrapper distribution fetch timed out and the sandbox lacked Android NDK/CMake. The baseline GitHub CI passed before this source change; the exact integrated revision still requires a fresh CI result.

The original Agent 1 report's 12 deferred historical finding IDs (F-08, F-09, F-10, F-12, F-15, F-17, F-22, F-24, F-25, F-26, F-27, F-28) remain unclassified because their source descriptions were not present in the delivered handoff package or current repository history. They are not treated as fixed, absent or waived.

**Agent 2 gate:** pending the new CI run for the Part 1 integration commit and a source review of the delivered handoff. Do not infer physical-device or full inference validation from host tests.
