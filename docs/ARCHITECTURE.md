# Architecture

## Android entry points

- MainActivity owns screen navigation, source/target selection, pipeline options and foreground API toggling. Source slots are shared with preview/live surfaces.
- SwapScreen, PlayerOverlay and SettingsScreen render UI state; they do not own native inference.
- LiveEngine owns CameraX frame analysis, preview/recording cadence and its PipeGuard lease. VideoSwapper and VideoFrames handle file decode, frame processing and muxing.
- Batch and BatchService own queued processing and per-item outcomes.

## Inference boundary

ModelPaths resolves the selected backend and model files. NativePipe is the Kotlin wrapper around libffnative.so; ffjni.cpp is the JNI boundary and ffpipe.cpp contains the native pipeline. NCNN is the CPU fallback. QNN support is an optional proprietary-SDK build path and is not verified on a physical handset in the current report.

The pipeline uses face detector, landmark, identity and swap components described in LICENSE_AUDIT.md. Model download metadata and SHA-256 validation are separate from inference code. No content-classifier is active: ContentGate.kt and native checkContent are compatibility seams that return ALLOW.

## Network boundaries

- ApiService starts the foreground Android service; ApiServer owns its bounded HTTP parser and routes. It binds to loopback by default. The optional LAN toggle binds broadly and is explicitly warned. There is no bearer authentication, so LAN mode is suitable only for a trusted network. exported=false only limits Android intents.
- BfsHosted is an optional external workflow. A consent dialog precedes image transfer. It checks the official Hugging Face Space metadata against a pinned commit before reading Gradio config or creating upload copies. Revision drift fails closed.

## Concurrency invariant

The native pipeline is process-global. Preview, API, live camera and batch entry points must not enter it concurrently; PipeGuard is the shared lease. Do not add a second pipeline owner or bypass the guard from a new UI/service path.
