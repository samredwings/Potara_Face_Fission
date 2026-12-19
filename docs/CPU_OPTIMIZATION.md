# Potara CPU optimization progress

This work follows the CPU optimization plan's order: reduce the resident model set first, convert only genuinely FP32 weights to FP16, then measure candidate file-backed loading techniques. Keep thread scheduling and paste-back changes separate. No performance claim is accepted without measurements on the Android target.

## FP16 model export

The current published \`ncnn_preview\` model set already identifies its NCNN weights as FP16 storage. The export utility verifies every input model file against its published byte size and SHA-256 before invoking the pinned NCNN \`ncnnoptimize\` tool with flag \`1\`.

A real conversion was run privately against the six published NCNN model pairs using NCNN commit \`e8a008917ed6e477b14abf48ccb3a95fe6a778f6\`. The input and output \`.ncnn.bin\` totals were both **603,903,564 bytes**. Parameter files changed by 25,331 bytes, but the weight binaries did not shrink. The exporter now rejects this as no FP16 weight reduction instead of counting graph/parameter changes as compression.

To run the export against a different manifest containing FP32 NCNN weights:

\`\`\`sh
python3 work/android/tools/optimize_ncnn_fp16.py \\
  --manifest /path/to/manifest.json \\
  --models-dir /path/to/downloaded-model-files \\
  --output-dir /tmp/potara-ncnn-fp16 \\
  --optimizer /path/to/ncnn/build/tools/ncnnoptimize
\`\`\`

The source manifest and model files are never overwritten. A separate \`ncnn_fp16_preview\` block is emitted only when aggregate \`.ncnn.bin\` weight bytes are reduced. No converted model binaries were committed or uploaded. The model repository contains model-specific upstream licensing terms; check them before redistributing any derived weights.

## File-backed loading experiment

A read-only \`MAP_PRIVATE\` mapping plus NCNN's bounded memory reader was implemented and exercised against the published detector, landmark, recogniser, swapper and enhancer pairs. The mapped version executed all five graphs with finite output tensors, but the identical host comparison showed a material peak-RSS regression:

| Loader | Peak host RSS |
|---|---:|
| Existing path-based NCNN loader | 1,442,852 kB |
| Mapped memory-reader experiment | 1,833,148 kB |
| Difference | **+390,296 kB (+27.1%)** |

The mapped loader therefore did **not** meet the memory objective for the current FP16 model set and has been removed from the production backend. The existing path-based loader remains in place. This avoids shipping a measured memory regression. The mapped source and its experimental tests were removed; the comparison is retained here so the same approach is not reintroduced without a better design and target-device evidence.

## Host smoke validation

The host smoke harness now allocates test input tensors using NCNN's aligned \`Mat\` allocator. Ordinary \`std::vector<float>\` inputs are not guaranteed to meet the wider alignment required by some x86 AVX/AVX-512 padding kernels; this was an alignment defect in the host test fixture, not a target Android CPU optimization.

With the aligned fixture and the pinned NCNN CPU build, the published \`yoloface\`, \`fan2d\`, \`arcface\`, \`hyperswap\` 1a and optional \`gpen\` graphs all loaded and produced finite output tensors. This is an x86 host graph smoke test, not an Android ARM64 or realme C71 run.

## Tracked embedding reuse

The single-face video tracker already skips YOLO face detection between periodic real detections, while recomputing 2DFAN4 landmarks on every frame so alignment follows current motion. The tracker now also caches the last 512-D ArcFace embedding.

ArcFace is skipped on a tracked frame only when all of the following hold:

- the detector tracker is active and its cached embedding is valid;
- the current 2DFAN4 confidence still meets the track-confidence threshold;
- \`swapperWeight\` is the default 0.5, making the target-identity blend coefficient exactly zero;
- per-person assignment, reference-face selection, and lip-reference selection are all inactive.

The raw and normalized embeddings are reused together. A confident real-detection frame refreshes the cache. Any track reset invalidates it. Non-default swapper weights continue to run ArcFace on every frame because the swapper blends the current target identity. Source-photo analysis, which uses \`noTrack\`, does not read or seed this cache.

Six source-contract regressions cover the cache lifetime, confidence/weight/selector gates, fresh recognition for non-default weights, and refresh/invalidation behavior. This is a CPU-work reduction in the tracked default-video path; its actual FPS, power and thermal benefit still needs an A/B run on the realme C71. No target-device speedup is claimed.

## Model replacement constraints

The MobileFaceNet candidates inspected in this pass produce 128-D embeddings, while Potara's current ArcFace/Hyperswap identity path uses 512-D embeddings. They are not drop-in replacements. A lighter recogniser must preserve the 512-D contract or be accompanied by a deliberate embedding migration and representative identity-quality evaluation. A lighter landmark model must also reproduce the current alignment contract before replacing 2DFAN4.

No target-device PSS, sustained FPS, thermal or face-identity improvement is claimed. Realme C71 physical-device validation remains required.


## Adaptive detector cadence (experimental, opt-in)

The single-face tracker now adapts the detector interval to the last tracked frame's
landmark confidence and normalized landmark displacement. The caller's configured
`trackPeriod` remains the hard upper bound; a request of zero still disables tracking.
A confident, low-motion track may use up to eight frames between real detections. A
moderate confidence/motion signal falls back to at most two frames, while low confidence,
large motion, or malformed landmark coordinates force detection on the next frame.

The policy does not apply to multi-face, reference-face, per-person assignment, or explicit
lip-reference modes: those paths continue to require fresh detections. The tracker still
runs 2DFAN4 on every frame and recomputes alignment; only YOLO detection and its whole-frame
letterbox are skipped. The recogniser embedding cache retains its existing stricter gates.

The feature does not increase any user's selected interval, and the shipping default remains
unchanged when `trackPeriod` is zero. Thresholds are conservative engineering defaults, not
calibrated from the realme C71. The real-device acceptance run must compare fixed cadence vs
adaptive cadence on the same consented clip, recording FPS, identity cosine, failed frames,
PSS and thermal state before enabling any more aggressive default.


## Assignment identity cache

The Swap screen's people row remains detector-only so ordinary preview frames do not pay
for landmarks and ArcFace recognition. Once the user makes the first explicit assignment
against a frozen people snapshot, the app now requests one full native face analysis. JNI
returns each face's box, detector score, and normalized 512-float identity in one flat
array. Kotlin matches those rows to the already displayed people using one-to-one IoU
matching rather than assuming detector order is stable, rejects malformed/non-finite or
zero-norm identities, and caches the mapping for subsequent taps on that snapshot.

Every tap then reuses the cached identity and calls the native assignment restore method;
it no longer re-runs detector, landmarker and recognizer for every person tap. The cache is
invalidated when the people snapshot is recaptured, cleared, or the target is reset. Source
list revisions and native source-slot count are still checked while holding `PipeGuard`.
The first assignment still requires one full analysis; this optimization primarily removes
repeated full-frame analyses when assigning multiple people.


## Real-device benchmark capture harness

Added `work/android/tools/capture_device_benchmark.sh` and `docs/DEVICE_BENCHMARK.md`
to make the required physical-device A/B run reproducible. The fixed baseline is
`trackPeriod=0` (Fast Video Off, detector every frame); the adaptive candidate is
`trackPeriod=4` (the confidence/motion policy is bounded by four). The protocol records
app logs/native stage timings, process CPU, PSS, thermal service state and battery
temperature, and requires repeated alternating trials plus visual identity review.

The harness has been syntax-checked and its contract tests pass. It has not been run
against the realme RMX5303 from this build environment, so there are no device measurements
or performance claims yet. Per-person/multi-face assignment intentionally bypasses the
adaptive tracker; use the documented single-largest-face workflow for this A/B test.
