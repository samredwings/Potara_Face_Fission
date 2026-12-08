# Potara CPU optimization — NCNN model storage

This work follows the CPU optimization plan's order: reduce the resident model set first, convert only genuinely FP32 weights to FP16, then reduce model-loading overhead. Thread, tracking and paste-back changes remain separate work items. Do not make performance claims without target-device measurements.

## FP16 export result

The current published \`ncnn_preview\` model set already identifies its weights as FP16 storage. The export utility verifies every input model file against its published byte size and SHA-256 before invoking the pinned NCNN \`ncnnoptimize\` tool with flag \`1\`.

The real conversion was run privately against the six published NCNN model pairs using NCNN commit \`e8a008917ed6e477b14abf48ccb3a95fe6a778f6\`. The input and output \`.ncnn.bin\` totals were both **603,903,564 bytes**. The optimizer changed parameter files by 25,331 bytes, but did not reduce weight bytes. The updated exporter correctly rejects that result as no FP16 weight reduction rather than counting graph/parameter changes as weight compression.

To run the export against another manifest that contains FP32 NCNN weights:

\`\`\`sh
python3 work/android/tools/optimize_ncnn_fp16.py \\
  --manifest /path/to/manifest.json \\
  --models-dir /path/to/downloaded-model-files \\
  --output-dir /tmp/potara-ncnn-fp16 \\
  --optimizer /path/to/ncnn/build/tools/ncnnoptimize
\`\`\`

The source manifest and model files are not overwritten. The exporter only emits a separate \`ncnn_fp16_preview\` block when the combined model **weight** bytes become smaller. No converted model binaries were committed or uploaded during this work. The model repository contains model-specific upstream licensing terms; do not redistribute derived binaries without checking those terms.

## Read-only mapped weight loading

The ncnn backend now owns each model's \`.ncnn.bin\` file with a read-only \`MAP_PRIVATE\` mapping. It checks that the path is a non-empty regular file, validates the mapped size and alignment, and uses a bounded NCNN memory reader to load the graph's weights.

The lifetime boundary is explicit: \`LoadedNet\` declares the mapping before the \`ncnn::Net\`. C++ destroys members in reverse declaration order, so the Net releases all reference-backed weight Mats before the mapping is unmapped. GPU agreement-probe nets use the same owner and lifetime rule.

The implementation does not claim a measured peak-PSS reduction. FP16 blocks that NCNN converts during model loading are still materialized into NCNN-owned tensors; only blocks that the pinned NCNN loader can safely reference remain backed by the mapped file. The benefit must be measured on the Android target rather than inferred from file size.

## Validation performed

- The mapped-file native unit test passes for read-only mapping, content stability after the file descriptor/path is removed, alignment, explicit reset, empty files, missing paths and non-regular files.
- Four Python mmap contract regressions pass, covering mapping lifetime, the bounded reader, and the GPU agreement probe's two mappings.
- The existing host CPU smoke harness was updated to provide NCNN-aligned input Mats. Its ordinary \`std::vector<float>\` input buffers were not sufficiently aligned for the host's AVX/AVX-512 padding kernels on Hyperswap; this was a harness issue, not a mapped-weight lifetime fault.
- The pinned host NCNN smoke test then loaded and executed \`yoloface\`, \`fan2d\`, \`arcface\`, \`hyperswap\` 1a, and optional \`gpen\`. All returned finite output tensors. This is an x86 host graph smoke test, not Android ARM64 or realme C71 validation.

## Model replacement constraints

The MobileFaceNet candidates found in this pass produce 128-D embeddings, while Potara's current ArcFace/Hyperswap path uses 512-D identity embeddings. They are not drop-in replacements. A lightweight landmark model must also reproduce Potara's current alignment contract before it can replace 2DFAN4.
