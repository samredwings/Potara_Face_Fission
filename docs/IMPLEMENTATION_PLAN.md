# Potara Face Fission — Implementation Plan

**Plan date:** 2026-12-15  
**Repository:** https://github.com/samredwings/Potara_Face_Fission  
**Target branch:** main only  
**Baseline commit reviewed:** b144918feea6d15412f7c1cedae77f5bae7d1c4a  
**Purpose:** Implement the requested background video-conversion, synchronized preview, Library, launcher-icon and feature-availability changes without rebuilding or destabilizing the existing application.

This is an implementation plan and source-status record. It is not a claim that the remaining work has already been implemented or device-tested.

## 1. Product requirements

The supported processing workflows are exactly these three:

1. **Image Swap** — process a still image and save/share the result.
2. **Video Swap** — convert a video in the background, with an ongoing task indicator, pause/resume/cancel, automatic completion/failure notification, and recoverable progress.
3. **Live** — use the camera for live face swapping.

Settings, the Library, saved-face management, and launcher-icon selection are supporting app surfaces, not additional processing workflows. Unsupported optional processors or unavailable backend/model combinations must be hidden or disabled with an accurate explanation. They must not show a download action when the current backend has no compatible model to download.

The application must continue a user-started conversion when the user presses Home, minimizes Potara, switches apps, or the Activity is recreated/destroyed. The conversion must not be owned by an Activity coroutine. An explicit user Cancel action is the normal way to cancel a job.

Android can still terminate work after a user Force Stop, an explicit system stop, device shutdown, a service time limit, or other system-level termination. The design must therefore persist checkpoints and offer recovery after the app is opened again; it must not promise immunity from Android's process and service controls.

## 2. Source-verified implementation status on main

Status meanings: **Implemented** = source path is present; **Partial** = a useful part exists but the requirement is incomplete; **Open** = implementation is still required; **Device QA** = source/build evidence exists but physical-device acceptance has not been demonstrated.

| Area | Status | Verified current state | Remaining work |
|---|---|---|---|
| Multi-face tracking guard | **Implemented / Device QA** | ffpipe.cpp uses needsFreshDetection for all-face, reference, assignment and lip-reference cases; current regression coverage is in work/android/tests/test_track_embedding_cache.py. | Keep the current implementation; add/retain behavioral multi-face fixtures and test a person entering mid-clip on a physical device. |
| Image Swap | **Implemented / Device QA** | Still-image preview/swap/save paths exist. docs/TESTING_STRATEGY.md records an emulator still-inference smoke test. | Complete physical ARM64 quality, large-image, no-face, orientation and memory tests. |
| Video Swap | **Partial** | VideoSwapper decodes, swaps, encodes and handles cooperative cancellation at frame boundaries. | Move single-video work out of MainActivity.lifecycleScope; add background service ownership, persisted job orchestration and segment checkpoints. |
| Batch conversion | **Partial** | BatchService runs the batch coroutine in a service scope; notification actions provide pause/resume/cancel; BatchJobStore persists an atomic manifest and per-item frame progress; completed clips can be retained. | Replace the in-memory Activity-capturing work closure with a durable job-ID worker. Add segment-level recovery; current interrupted clip restarts from its beginning. Add completion/failure notifications. |
| Video pause/resume | **Partial** | Batch pause/resume is implemented through BatchStatus and VideoSwapper.awaitFrame. | Add pause/resume for single-video jobs and make both job types share the same controls and job state machine. |
| Ongoing notification | **Partial** | BatchService creates an ongoing notification with batch progress and actions. | Extend to single-video jobs; show current filename, frame progress, elapsed time and correct paused/running state. |
| Completion/failure notifications | **Open** | Current BatchService removes its ongoing notification when the worker ends; it does not publish a distinct success/failure notification. | Add explicit terminal notifications with deep links to the Library/job result and meaningful failure detail. |
| Crash/process-death recovery | **Partial** | BatchJobStore uses AtomicFile and stores job/item metadata and frame progress. Completed clips survive. | Resume from the last independently finalized video segment, not from the start of the interrupted clip. Add recovery after process death and relaunch. |
| Before/after preview UI | **Partial** | SwapScreen already renders a draggable before/after comparison slider; seek/trim preview exists. | During conversion, the original pane does not advance with the converted frame. VideoSwapper.onFrame currently receives the post-native BGR buffer only. Send an immutable original/result frame pair with the same presentation timestamp and update both panes atomically. |
| Library | **Partial** | Saved-face records and a saved-face picker/popup exist; image/video save/export actions exist. | Add a unified Library destination for saved images, saved videos, saved faces and recoverable/recent jobs, with open/share/delete/storage actions. |
| About/support cleanup | **Open** | SettingsScreen.kt still renders the Support section including Buy Me a Coffee and other-project promotion. | Remove promotional content; retain author attribution, upstream references and required licensing notices. Reuse the freed area for Library access/entry points rather than more promotion. |
| Launcher icon selection | **Open** | AndroidManifest.xml points to fixed @mipmap/ic_launcher and @mipmap/ic_launcher_round; MainActivity is the single launcher entry. | Add selectable built-in launcher aliases; ensure exactly one launcher component is enabled and the old icon is not left active. A user-photo home-screen shortcut, if provided, must be labelled as a shortcut rather than a replacement APK icon. |
| Feature availability | **Partial** | Some optional processors already check backend/model availability and avoid offering an absent download. | Make the three supported workflows clear; hide/disable unsupported processors and controls consistently across CPU/Vulkan/QNN builds with a specific prerequisite explanation. |

### 2.1 Existing patch disposition

The two recently attached multi-face patches must not be blindly reapplied:

- potara_multi_face_fix.patch contains broader tracking, face-selection and error-propagation changes whose substantive logic is already represented in current source.
- potara_multi_face_tracking_fix.patch is an older, narrower alternative using allowSingleFaceTrack. Current main uses needsFreshDetection plus a mutex-protected lip-reference snapshot. The current regression test also asserts the newer implementation.

Treat these attachments as audit/reference material, not as pending patches. Re-test the current implementation instead of applying stale hunks.

## 3. Priority and implementation sequence

### Phase 0 — Baseline and regression guard

**Goal:** preserve the working stable application and establish a precise starting point.

1. Confirm main is at the expected current head before editing; inspect the working tree and recent commits.
2. Run the existing Python, Kotlin/Robolectric, lint and CI checks using docs/BUILD_INSTRUCTIONS.md and docs/TESTING_STRATEGY.md.
3. Keep the current needsFreshDetection native guard. Do not replace it with either uploaded patch.
4. Add or update source regressions for the current tracker guard, the preview frame-pair callback contract, service job ownership, notification states and launcher alias uniqueness.
5. Reconcile old audit findings against current source before carrying any finding forward. Findings in POTARA_AUDIT_FINAL.md are not automatically open merely because the older audit says so.

**Exit criteria:** current baseline SHA, test output and CI status are recorded; no unrelated pipeline rewrite is introduced.

### Phase 1 — Durable video job engine and automatic background continuation (P0)

**Goal:** single-video and batch conversion continue after the app is minimized and are not tied to Activity lifetime.

1. Refactor the current BatchService into a general media-job foreground service (or a clearly shared service/runner pair). The service must receive a durable jobId, not an in-memory suspend closure that captures MainActivity state.
2. Move job inputs and processing state into a durable job record. Keep UI state as an observer of the job store/service, not as the owner of the conversion coroutine or native pipeline.
3. Start the service automatically when the user starts Video Swap. The same engine should run batch jobs so single and batch conversions share lifecycle, notifications, pause/resume and recovery logic.
4. Acquire/release PipeGuard and native resources entirely inside the job runner's try/finally. Activity recreation, navigation and observer disconnection must not release the pipeline or cancel the worker.
5. Change the conversion service declaration from the current dataSync type to Android's mediaProcessing type where applicable, add the required FOREGROUND_SERVICE_MEDIA_PROCESSING permission, and implement the platform timeout path. This service type is intended for media conversion; Android 15 documents a six-hour-per-24-hour time allowance shared by the app's media-processing foreground services. Stop cleanly on completion/failure and checkpoint/stop on timeout rather than assuming unlimited execution.
6. Keep POST_NOTIFICATIONS permission handling and ensure the foreground service starts promptly with a valid notification. Test notification-denied behavior without pretending a hidden task is user-visible.
7. Add a persistent in-app task indicator showing active job, file name, progress, elapsed time and current state. It should be visible from the main app surfaces while a job is active.

**Required job states:** QUEUED, PREPARING, RUNNING, PAUSE_REQUESTED, PAUSED, RESUMING, FINALIZING, COMPLETED, FAILED, CANCELLED, and RECOVERABLE/INTERRUPTED.

**Exit criteria:** starting Video Swap starts the service; pressing Home/minimizing/switching apps/rotating does not cancel it; Activity destruction does not release native state; service and in-app indicators agree on job state.

### Phase 2 — Unified pause/resume/cancel and terminal notifications (P0)

1. Add the same Pause, Resume and Cancel behavior to single-video jobs and batch jobs.
2. Pause at a safe decoded-frame/segment boundary. Do not interrupt a blocking MediaCodec or native call mid-frame. Finalize and commit the in-progress segment before reporting PAUSED.
3. Resume from the last committed timestamp/segment and restore all settings and selected face/source assignments.
4. Cancel at a safe boundary, stop feeding new frames, drain/release codecs and muxers, mark the job CANCELLED, and clean up only uncommitted temporary output. Do not report a partial file as a completed result.
5. Maintain one ongoing notification while a job is active/paused. Update the action label between Pause and Resume. On success, publish a separate completion notification; on error, publish a separate failure notification with a useful stage/reason. Notification taps open the matching Library item/job details.
6. Handle Android 15 mediaProcessing timeout by committing the latest safe checkpoint, marking the job recoverable, releasing codecs/native ownership, and stopping the service within the system deadline.

**Exit criteria:** UI and notification actions produce the same state transitions; no duplicate worker can start for one job; completion and failure are visible after the Activity is gone.

### Phase 3 — Segment checkpoints and process-death recovery (P0)

**Goal:** recover from process interruption without reprocessing already committed video.

1. Evolve BatchJobStore (or introduce a versioned job store) to persist: job ID/type, target URI and read grant, source URI(s), model/backend and swap options, face assignments/reference/lip targets, optional voice source and trim range, video trim, output FPS/size, destination, state, segment index, last committed input/output PTS, frame count, segment paths and integrity metadata.
2. Process video into independently finalized, independently playable temporary segments. A checkpoint is valid only after its segment muxer is stopped successfully and the segment has been validated; then atomically commit the manifest update.
3. Use keyframe-aware input seeking on resume. Seek to a sync frame at or before the last committed input timestamp, decode/discard frames up to the first uncommitted timestamp, and avoid duplicating the last committed frame.
4. Keep video and audio timelines aligned. Each segment must record its source time range and output timestamp offset. Final assembly must remux compatible audio/video segments into one playable output with monotonic timestamps and preserved audio timing; do not concatenate arbitrary MP4 byte streams.
5. On recovery, validate committed segment files and manifest version. Remove orphan/uncommitted temporary segments, preserve valid committed segments, and restore the job as resumable. If an input URI grant or source file is unavailable, mark the job failed with a precise recovery action rather than silently resetting it.
6. On app launch, surface interrupted jobs in the Library with Resume and Discard actions. Do not automatically start conversion from a boot receiver. A relaunch after Force Stop requires the user to open the app and resume.
7. Delete temporary segments only after final assembly and Library registration succeed, or after the user discards the job.

**Exit criteria:** kill the app process during segment N, relaunch, resume from N+1, and verify no duplicate/missing output frames, correct duration, monotonic timestamps, and synchronized audio. A restart of the interrupted clip from frame zero does not pass.

### Phase 4 — Synchronized original/result preview (P0)

1. In VideoSwapper, preserve a copy of each decoded, upright, resized original frame before calling NativePipe.processFrameAt, which mutates the BGR buffer in place.
2. After native processing, deliver an immutable preview frame pair: original frame, processed frame, dimensions, and the same input presentation timestamp (ptsUs).
3. Convert/copy the pair into UI-safe bitmaps before the reusable native buffers are reused. Avoid sending references to mutable/reused arrays across threads.
4. Update the PreviewUi original/result values as one state update. The before/after slider must compare the two images from the exact same timestamp.
5. When frame decimation drops a frame for output FPS, do not advance either pane for that dropped frame. Both preview sides advance only when the corresponding output frame is produced.
6. Preserve the existing draggable slider and trim scrubbing. Fix the frame feed, not the visual control. Keep the last valid pair after conversion ends or return to the selected seek frame and refresh.

**Exit criteria:** during a real conversion, both original and swapped sides move together; the divider reveals the same moment on both sides; scrub/trim remains responsive; no stale frame from a previous target appears.

### Phase 5 — Library and removal of promotion (P1)

1. Add a first-class Library destination. The main processing choices remain Image Swap, Video Swap and Live; Library is a supporting destination.
2. Provide Library sections for Images, Videos, Saved Faces, and Jobs (active, paused, completed, failed and recoverable).
3. Register completed image and video results in the Library. Persist content URIs/managed file paths and metadata (display name, dimensions, duration, creation time, source job ID); do not rely on an Activity's in-memory File reference.
4. Migrate/reuse existing saved-face records and picker behavior. Do not break saved source faces or assignment workflows.
5. Provide Open/Preview, Share, Delete and storage-location actions. Confirm destructive deletion and remove thumbnails/metadata/temporary files consistently. Do not expose unfinished segment files as completed gallery items.
6. Remove the Buy Me a Coffee card/button and unrelated-project promotion from Settings > About. Preserve author attribution, upstream project acknowledgement, license links and third-party notices.
7. Reuse the recovered space for clear Library access and useful app information, not replacement promotional content.

**Exit criteria:** saved images, videos and faces survive app restart; items open/share/delete correctly; active and interrupted jobs are discoverable; About retains attribution/licensing but no coffee or unrelated-project promotion remains.

### Phase 6 — In-app launcher icon selection (P1)

1. Add a small set of built-in Potara icon designs, including adaptive and round launcher assets.
2. Declare a launcher activity-alias for each built-in icon, all targeting the existing MainActivity. Move the MAIN/LAUNCHER intent filter off the direct MainActivity entry so it cannot remain as an extra old icon.
3. In Settings, show each icon preview and a Select action. Persist the chosen alias.
4. On selection, enable the chosen alias and disable every other launcher alias. Ensure the transition cannot leave zero enabled launchers or two active launcher icons. Use PackageManager component-state APIs and verify the installed package's launcher query after each change.
5. On startup, reconcile alias enabled state with the stored selection, including after app updates or restore.
6. If a custom photo icon is offered, implement it as a pinned home-screen shortcut with a photo bitmap and a clear label. Explain that this is a shortcut, not a dynamically generated APK launcher resource. The built-in alias choice is the actual application icon switch.
7. Test launcher refresh on Pixel and at least one OEM launcher; document any launcher-cache delay without treating the old app entry as an acceptable result.

**Exit criteria:** choosing an icon changes the actual installed app launcher entry; the old default icon no longer remains as a second entry; app launch and deep links still target MainActivity.

### Phase 7 — Feature availability and three-workflow scope (P1)

1. Keep Image Swap, Video Swap and Live as the only enabled processing workflows.
2. Audit every optional processor/control against the active backend, model manifest, model files and device runtime. A UI control is enabled only if the matching model and execution path are available in that build.
3. Hide or disable unavailable processors and show a concise reason such as “Not available in this CPU build” or “Requires the LivePortrait model set on a supported runtime.” Do not show a download button when ModelPaths.filesFor(...) returns no compatible files.
4. Disable unimplemented experimental workflows rather than presenting controls that appear functional. Do not remove working source/target selection, output settings, model management, diagnostics or required controls for the three supported workflows.
5. Keep the Live entry available in the stable package. Do not accidentally make Live development-only while cleaning up unavailable features.
6. Keep translations synchronized for every changed availability/status string.

**Exit criteria:** the UI exposes the three supported processing workflows; unsupported processors cannot be enabled or start misleading downloads; core configuration and support surfaces still function.

### Phase 8 — Acceptance, regression and release verification (P0/P1)

Run tests on CPU ARM64 and Vulkan ARM64 builds. CI build success is necessary but not sufficient. Verify on a physical ARM64 phone, including the realme C71 target when available.

| Test | Pass condition |
|---|---|
| Image Swap | Single/multiple face, no face, orientation and large input behave correctly; output reopens and is saved to Library. |
| Video Swap in foreground | Output plays; audio duration and timestamps are correct. |
| Video Swap minimized | Press Home and switch apps; processing continues and notification progress advances. |
| Activity recreation | Rotate/recreate/destroy Activity; service continues and the UI reattaches to the same job. |
| Pause/resume | Pause waits for a committed safe boundary; resume continues without duplicate/missing frames. |
| Notification actions | Pause, Resume, Cancel, completion and failure all work while Activity is absent. |
| Process-death recovery | Kill process during a segment; valid segments survive and Resume begins at the next uncommitted timestamp. |
| Audio/video sync | Original audio or replacement voice remains aligned after segment assembly. |
| Preview pair | Original and swapped preview advance in lockstep at the same PTS during conversion. |
| Library | Images, videos, saved faces and recoverable jobs survive relaunch; open/share/delete work. |
| Launcher icons | Every built-in icon can be selected; exactly one launcher entry remains enabled. |
| Feature gating | Only Image Swap, Video Swap and Live processing workflows are active; unsupported options explain why. |
| Lifecycle and resources | No leaked PipeGuard, codec, muxer, extractor or native graph handles across completion, cancel, failure or timeout. |
| Runtime/device | Record backend, Android version, ABI, RAM, PSS/RSS high-water, elapsed time and thermal state. |

Record test command, commit SHA, APK SHA-256, device/model/Android version, test inputs (hashes only), expected/actual result and logs. Do not commit user media or model weights.

## 4. Architecture target

- **Swap UI / MainActivity:** observer and command surface only.
- **Image Swap:** keep the existing still-image preview/process path.
- **Video Swap / Batch:** durable JobStore keyed by jobId, then a media-processing foreground service and VideoJobRunner.
- **VideoJobRunner:** restore inputs/settings; acquire PipeGuard; decode, swap and encode; send original/result preview pairs; finalize and validate segments; commit checkpoints; handle pause/resume/cancel/recovery; remux the completed output; register it in the Library.
- **Live:** keep the existing LiveEngine/NativePipe path.
- **Notifications and in-app task indicator:** observe the same persisted job state.
- **Library:** saved Images, Videos, Faces and Jobs.
- **Settings:** runtime/model configuration and launcher icon selection.

The service must own job execution and native resource lifetime. The Activity must not pass a closure containing UI references as the durable work definition. Compose screens observe persisted job state and send commands by job ID.

## 5. Android platform notes

- Android's mediaProcessing foreground-service type is intended for long-running media conversion. It requires FOREGROUND_SERVICE_MEDIA_PROCESSING; Android 15 documents a six-hour-per-24-hour time limit shared by the app's media-processing foreground services. Implement Service.onTimeout(...) on API 35+ and stop cleanly after persisting a checkpoint. Older supported Android versions do not provide the same timeout callback, so the worker must still stop proactively.
- A foreground service is the mechanism for continuing a user-started conversion while the Activity is not visible. It does not override Force Stop, explicit user/system stop, device shutdown or platform resource limits. The recovery contract covers relaunch and resumption from persisted checkpoints.
- Launcher switching uses manifest activity-alias entries and PackageManager component-enabled state. The direct MainActivity must not remain a competing MAIN/LAUNCHER entry.

Official references:

- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/about/versions/15/changes/foreground-service-types
- https://developer.android.com/develop/background-work/services/fgs/timeout
- https://developer.android.com/guide/topics/manifest/activity-alias-element
- https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSetting(android.content.ComponentName,int,int)

## 6. Repository execution rules

1. Work directly on main; never create a branch and never force-push.
2. Before each write, inspect the current head and expected file SHA. Reject stale updates rather than overwrite concurrent changes.
3. Make small, logically grouped commits and keep this plan/status documentation current.
4. Reuse the existing video decoder/encoder, native pipeline, PipeGuard, BatchJobStore, saved-face model and preview slider wherever safe. Refactor ownership; do not replace working algorithms without evidence.
5. Do not commit model weights, proprietary SDK files, signing keys, credentials, or user media.
6. Record actual results. A successful compile/CI run is not physical-device functional validation.

## 7. Immediate next implementation slice

1. Add regression tests for the current source behavior and stale patch disposition.
2. Design/version the durable job schema and move single-video execution into the service-owned job runner.
3. Generalize batch execution to the same runner; keep existing batch behavior passing during migration.
4. Introduce mediaProcessing manifest/permission/start/timeout handling and a unified task notification.
5. Add single-video pause/resume/cancel and completion/failure notification paths.
6. Add finalized segment checkpoints and relaunch recovery before presenting the feature as crash-resumable.
7. Fix the original/result frame-pair callback and preview state update.
8. Build the Library, About cleanup, launcher aliases and availability gating.
9. Run CI and physical-device acceptance tests; update UPGRADE_PROGRESS.md with verified results.

**Definition of complete:** a minimized app continues user-started conversion; the user can monitor, pause, resume or cancel it; success/failure is notified; interruption resumes from a finalized checkpoint without missing/duplicated frames; original/result preview stays synchronized; Library and launcher selection work; and only the three specified processing workflows remain enabled.