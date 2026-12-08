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

## Model replacement constraints

The MobileFaceNet candidates inspected in this pass produce 128-D embeddings, while Potara's current ArcFace/Hyperswap identity path uses 512-D embeddings. They are not drop-in replacements. A lighter recogniser must preserve the 512-D contract or be accompanied by a deliberate embedding migration and representative identity-quality evaluation. A lighter landmark model must also reproduce the current alignment contract before replacing 2DFAN4.

No target-device PSS, sustained FPS, thermal or face-identity improvement is claimed. Realme C71 physical-device validation remains required.
