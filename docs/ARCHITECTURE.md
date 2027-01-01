# Architecture

## Android entry points

- `MainActivity` owns navigation, source/target selection, pipeline options and foreground API toggling. Source slots are shared with preview/live surfaces.
- `SwapScreen`, `PlayerOverlay` and `SettingsScreen` render UI state; they do not own native inference.
- `LiveEngine` owns CameraX frame analysis, preview/recording cadence and its `PipeGuard` lease. `VideoSwapper` and `VideoFrames` handle file decode, frame processing and muxing.
- `VideoJobService`/`VideoJobAgent` own the durable single-video job-ID lifecycle and segmented resume. `BatchService` owns a service coroutine and persists the queue, but it receives a compatibility callback from `MainActivity`; after process death it restarts the interrupted current clip from frame zero rather than from a segment checkpoint. Library reads both `VideoJobStore` and `BatchJobStore`.

## Inference boundary

`ModelPaths` resolves the selected backend and model files. `NativePipe` is the Kotlin wrapper around `libffnative.so`; `ffjni.cpp` is the JNI boundary and `ffpipe.cpp` contains the native pipeline. NCNN is the CPU fallback. QNN support is an optional proprietary-SDK build path and still requires physical Qualcomm/HTP validation.

The pipeline uses face detector, landmark, identity and swap components described in `LICENSE_AUDIT.md`. The Android model downloader verifies an APK-pinned SHA-256 for the model manifest, then verifies every downloaded file against the manifest's own byte count and SHA-256. No content classifier or `ContentGate` source path is active.

## Network boundaries

- `ApiService` starts the foreground Android service; `ApiServer` owns a bounded HTTP parser, a two-worker/fixed-queue request pool and routes. It binds to loopback by default. LAN mode is explicit opt-in: each start gets a fresh 256-bit session token, protected routes require that token, Host is allow-listed and POST Origin must match. The landing page and minimal liveness response remain public. The API is cleartext HTTP, not TLS; use it only on a trusted network or through USB/loopback forwarding.
- `BfsHosted` is an optional external still-image workflow. A consent dialog precedes image transfer. It checks the official Hugging Face Space revision and live Gradio schema before preparing/uploading images; revision/schema drift fails closed. The Android client exposes the Space's Turbo and Base modes, 1K/1.5K/2K resolution, steps, LoRA strength, seed/randomize and prompt controls. Turbo uses the Space's Viggle adapter/six-step scheduler; Base uses the non-Turbo quality path. The Space itself loads Qwen-Image-2.1 and the BFS/Turbo LoRAs: the Android APK does not download a duplicate hosted model set. Source/target frames are normalized to upright lossless PNG, and the downloaded result is dimension/pixel bounded. A personal Hugging Face token is sent only to Hub revision metadata, not to the public Space's inference/upload endpoints.

## Concurrency invariant

The native pipeline is process-global. Preview, API, live camera, video export and batch entry points must not enter it concurrently; `PipeGuard` is the shared lease. Never bypass the guard from a new UI/service path. Media decoder/encoder/muxer/extractor handles are scoped to one render and are released in reverse acquisition order on both success and failure.
