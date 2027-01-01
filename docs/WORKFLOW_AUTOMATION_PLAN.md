# Potara local media workflow agent

**Status:** registered implementation plan; package migration and local video API no-face parity are implemented in source and source-tested; workflow orchestration and hosted-video stages are not implemented yet.
**Owner:** Potara Android application.
**Operating target:** on-device NCNN CPU by default, with an explicit optional Hugging Face route.
**Related audited plans:** `IMPLEMENTATION_PLAN.md`, `DEVICE_ACCEPTANCE.md`, `TESTING_STRATEGY.md`, and the 2027-01-01 audit/execution-plan handoffs.

## What exists today

- Still-image local processing runs through the on-device native pipeline.
- Single-video work already uses `VideoJobAgent`, `VideoJobService`, `VideoJobRunner` and persisted segment manifests. It supports segment recovery, cancellation, delivery retry and Library job status.
- Batch state is persisted by `BatchJobStore`; `BatchService` still uses a compatibility callback from `MainActivity`. On process death, its active clip restarts from the beginning instead of resuming from a video segment checkpoint.
- `BfsHosted` is a pinned, consent-gated Hugging Face Space client for still images only. It validates the Space revision/schema before uploading user images.
- There is no folder watcher, file-provided workflow definition, mixed local/remote multi-file coordinator, or stop-file loop.

Therefore the earlier “local agent” goal is **partially implemented**: the per-video deterministic job agent exists, but the end-to-end file-driven continuous workflow does not.

## Product behavior

Build a deterministic, on-device workflow coordinator, not an LLM agent. It should accept an explicit user-created workflow file, process only the listed/authorized media, and stop at the declared limit or a user-created stop signal. It must not silently crawl the gallery, select arbitrary files, upload media, or run indefinitely.

Each job chooses a route independently:

- `LOCAL_CPU`: local NCNN CPU only; no network request for inference.
- `HF_SPACE`: upload only after a visible per-workflow consent and per-job confirmation; local model files remain untouched.
- `AUTO` is not part of the first release. Do not silently upload if local processing fails.

The normal CPU build remains hybrid-capable. `-PofflineOnly=true` is an explicit build profile that hides and rejects hosted processing and forces API binding to loopback. CPU-only compilation itself must not disable online features.

## Workflow file and stop semantics

Proposed versioned JSON workflow, imported through Android's Storage Access Framework:

```json
{
  "schemaVersion": 1,
  "mode": "once",
  "maxJobs": 1,
  "stopFile": "STOP",
  "outputFolderUri": "content://...",
  "jobs": [
    {
      "inputUri": "content://...",
      "referenceUri": "content://...",
      "mediaType": "video",
      "route": "LOCAL_CPU"
    }
  ]
}
```

For continuous operation, `mode` may be `watch`; each newly discovered file is enqueued once using a persisted canonical URI/content fingerprint. The worker must check a user-controlled stop marker between jobs and at all safe video segment boundaries. `maxJobs` and an overall time limit are hard caps. Stop means stop accepting new work, finish or safely cancel the active segment according to user choice, persist state and publish only verified outputs.

This JSON is a proposal, not a frozen public contract. Finalize it with schema/versioning tests before shipping. Directory watching must use SAF/document-provider access rather than assuming unrestricted filesystem paths.

## Hosted video adapter gate

The user intends to provide a Hugging Face Space URL for video processing. Do not guess its API, Gradio queue protocol, input field order, output handling, model revision, license or data retention. Once the exact URL is supplied:

1. Inspect its public source/config and pinned revision; map video upload, progress, cancellation and result download without sending private media during discovery.
2. Record code/model/license provenance and retention/privacy behavior. Reject the integration if terms or request flow are unclear.
3. Implement a separate `HostedVideoProvider` interface and adapter; do not merge it into the still-image `BfsHosted` parser.
4. Require explicit user consent before transfer; show destination host, source/target roles and upload size. Do not transmit HF tokens to `hf.space` hosts.
5. Add bounded upload/download, cancellation, MIME/codec/duration/size validation, output integrity checks, temporary-file cleanup and failure reporting.
6. Route each job explicitly to local CPU or hosted processing. Remote failure must not trigger an upload fallback or mark output successful.
7. Test with synthetic/non-person fixtures or mock HTTP responses first; perform real Space testing only with user-authorized media.

Until that review is complete, the hosted-video route remains **blocked** and the app must retain local CPU video processing.

## Execution phases and dependency order

| Phase | Priority | Work | Exit evidence |
|---|---|---|---|
| W0 | P0 | Rename package namespace/application IDs to `com.potara.facefission`; update JNI symbols, ProGuard, workflows, test paths and migration notes. | **Source implemented/tested; CI verified** on `98fdfaaff80c72129e4f00fd0db7cd094028987f` by Android CPU/JVM, CPU APK and Vulkan APK workflows. Python contract suite covers JNI/package/workflow names. Legacy app remains separately installable; model export/import path documented. Physical-device migration acceptance remains open. |
| W1 | P0 | Preserve both local CPU and optional online capability; make offline-only an explicit build profile rather than a CPU build synonym. | CPU workflow verifies NCNN CPU; default hybrid build retains hosted still route; offline-only tests prove remote route and LAN are blocked. |
| W2 | P0 | Review the exact HF video Space URL and rights/protocol; define `HostedVideoProvider`. | Pinned API/schema, license/privacy disposition, mock protocol tests and explicit user consent. Blocked until the Space URL is supplied; the GitHub Android app URL is not the video Space endpoint. |
| W3 | P1 | Add versioned workflow-file parser, URI validation, persisted coordinator/job queue and explicit per-job route. Reuse existing video job engine instead of duplicating segment recovery. | Parser rejects malformed/ambiguous inputs; restart does not duplicate jobs; local and hosted routes remain isolated. |
| W4 | P1 | Add foreground worker controls (start, pause, resume, stop, maximum jobs/time), stop-marker checks, progress and output folder delivery. | Rotation/process-death/cancel/retry tests; active local video resumes from committed segment; stop marker prevents subsequent work. |
| W5 | P1 | Device acceptance on RMX5303 with CPU profile and consented fixtures. | Mixed still/video queue, output hashes/metadata, recovery, storage, battery/thermal measurements; hosted upload separately approved and evidenced. |

## Upstream comparison: `AbrahamPaulJ/ff-android`

Repository metadata identifies this as an independent Android port with offline NPU/GPU/CPU backends, no server/upload in its described local path, and a `main` branch last pushed 2026-12-25. Recent commits include result restoration after background video completion, codec-failure cleanup, video finalization behavior and `/swap_video` no-swap error handling.

The current Potara tree already has stronger/overlapping structures for important areas: durable job-ID/segment manifests, explicit delivery state/retry, cancellation boundaries, `MediaResourceScope`, and a separate hosted still client. Do not wholesale-copy upstream files: its package, product policies, pipeline and model licensing differ. Candidate fixes must be compared against Potara tests and imported only when a specific gap is reproduced.

Initial comparison disposition:

- **Background result persistence:** Potara's persisted `VideoJobStore`/`VideoJobAgent` and Library job records are the intended equivalent; test foreground UI recreation and background completion on device rather than importing a second `OutputRecord` store.
- **Video codec failure cleanup:** Potara has scoped codec release and segment validation. Verify parity with the upstream final-frame-stall cases in the device suite; import only a narrowly missing cleanup behavior.
- **No-face API status:** compare current `/swap_video` outcome semantics with upstream's 422 contract and add parity only if the Potara local API is still ambiguous.
- **Adopted:** Potara now returns 422 when the local video API detects no face across the clip; the response and diagnostic count detected faces, not a claim that each face was swapped.
- **No upstream agent/folder-watch implementation was found in the reviewed recent commit list.** The workflow coordinator remains Potara-specific.

## Safety and acceptance boundaries

- Processing likenesses requires consent from every depicted person; unattended mode is not permission to process arbitrary gallery contents.
- Online mode is not a CPU accelerator: it transfers the selected media to an external service. Label it clearly and require explicit consent.
- Use an app-private durable queue; do not write a stop file into a user-selected source directory without confirmation.
- Preserve `LOCAL_CPU` as the deterministic default, with NCNN GPU/Vulkan off unless the user explicitly selects another supported profile.
- Do not declare the workflow complete from source-contract tests alone. Device lifecycle, output correctness and data-transfer behavior require separate acceptance.
