# Part 3 — Library, UX, performance and release handoff

**Repository:** https://github.com/samredwings/Potara_Face_Fission  
**Branch:** `main` only  
**Starting main SHA:** `652510efc9fcae8940da6beda4804d4a31b76c76`  
**Last verified main SHA at report update:** `4c56269bd7f01c9e51a723189c6e30bc1a3ed98b`

## Delivered and committed

| Area | Result |
|---|---|
| Library navigation | Added a Library destination alongside Swap, Live and Settings. |
| Images / Videos | Reads app-owned `Pictures/Potara Face Fission` and `Movies/Potara Face Fission` MediaStore entries. Supports opening the media in the app, sharing its content URI, deleting the entry, and viewing its relative storage location. |
| Saved Faces | Reuses the existing `SavedFace` Compose state, `savedDir()`, selection callback and confirmation-based delete callback. No record migration or second saved-face store was introduced. |
| Jobs | Reads Part 2's `filesDir/video-jobs/<job-id>/job.json` records using `VideoJobStore`; displays state/progress and calls the existing `VideoJobService` pause/resume/cancel actions. Also reads the existing `batch-job.json` snapshot via `BatchJobStore`, displays each queued item's state/progress/output and exposes the existing `BatchStatus` pause/resume/cancel controls while the batch service is active. Completed single-video records can be removed. |
| About | Removed Buy Me a Coffee and unrelated-project promotional links. Kept the existing author attribution, project link, upstream FaceFusion link, licence link and licence note. |
| Launcher icon | Added the supplied Potara Emerald art as `mipmap-nodpi/ic_launcher_emerald.png`. Added Classic and Emerald `activity-alias` launcher entries and a Settings selector. MainActivity's direct LAUNCHER filter is removed. The manager enables the selected alias before disabling the other alias. |
| Processor availability | Kept the existing `ModelPaths.present` and native runtime checks. Did not integrate Agent 3's filename-pattern heuristic because it did not map reliably to the actual model inventory and backend-specific model names. |

## Commits on main

- `ac39009808886fa3d1d203b196ad85bfa6781387` — Library destination, Saved Faces integration, launcher aliases/selector, supplied Emerald icon, and About promotional cleanup.
- `7e04cfda26415b4ad639bb33672b4283776c4378` — Saved Faces state integration correction.
- `641c62cd0ce3aef13433e08176d1fc2753cf56b5` — Removed unsupported `roundIcon` attributes from activity-alias declarations.
- `4c56269bd7f01c9e51a723189c6e30bc1a3ed98b` — Included the persisted batch queue snapshot and active batch controls in the unified Jobs section.

## Verification status

- Python regressions, ARM64 native compile-only step, Kotlin/Robolectric, lint, and Release Kotlin compilation are being checked by GitHub Actions for the Part 3 integration. See the latest commit's Actions page before treating these as complete.
- On the immediately preceding Part 2 fix commit `652510e`, Android CPU/JVM checks passed and the NCNN Vulkan Debug APK workflow passed. The NCNN CPU APK workflow failed while Robolectric attempted to resolve test dependencies; its logs show `java.io.IOException` from `HttpURLConnection`. This is recorded as an infrastructure/dependency-resolution failure, not a clean CPU APK build.
- No physical Android device was available for this integration. Launcher switching, relaunch/upgrade behaviour, notification deep-links, media permissions, and background recovery have not been physically exercised.
- No new performance measurements were taken. The existing emulator numbers in `PERFORMANCE_REPORT.md` remain historical and are not attributed to Part 3.
- No new model redistribution licence audit or signed Release APK was produced.

## Known gaps — Part 3 is not fully complete

1. Batch queue history is displayed from the existing `BatchJobStore` snapshot, but process-death recovery/restart for batch work remains the existing Part 2 behaviour and was not physically validated. The Library does not invent a new batch recovery path.
2. The Images/Videos sections list outputs published in the app's MediaStore folders. Unpublished/private intermediate outputs remain represented through their job records, not as general gallery rows.
3. The complete processor/backend gating matrix has not been validated on QNN, NCNN CPU and NCNN Vulkan devices. Existing model-presence/native checks are preserved; do not claim all optional processors are supported.
4. No device QA matrix was run for fresh install, missing/corrupt models, no-face/multi-face, orientations, large/corrupt media, pause/resume/cancel, process recovery, storage exhaustion, camera permissions, relaunch or thermal stability.
5. No new cold/warm load, PSS/native allocation, frame latency, storage-growth, battery or thermal metrics were measured.
6. No signed release build, APK SHA-256 release record, or physical-device acceptance was produced.

**Final release status:** Not release-ready. The Library and icon work is integrated on `main`; release gates remain open pending CI completion, batch-job Library integration, backend/device QA, performance measurements, licence/permission review and a reproducible signed release build.
