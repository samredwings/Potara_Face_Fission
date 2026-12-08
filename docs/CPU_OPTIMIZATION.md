# Potara CPU optimization — NCNN FP16 model export

The CPU optimization work follows the order in the project CPU optimization plan: reduce the model set first, then convert eligible NCNN weights to FP16, then work on file-backed weight loading and runtime scheduling. Do not tune the thread count or change paste-back behavior ahead of the model-size work.

## Build a separate FP16 model block

The repository's current \`ncnn_preview\` manifest block is the untouched baseline. The export tool verifies every input file's byte size and SHA-256 against that block before invoking the pinned NCNN \`ncnnoptimize\` utility with FP16 flag \`1\`.

\`\`\`sh
python3 work/android/tools/optimize_ncnn_fp16.py \\
  --manifest /path/to/manifest.json \\
  --models-dir /path/to/downloaded-model-files \\
  --output-dir /tmp/potara-ncnn-fp16 \\
  --optimizer /path/to/ncnn/build/tools/ncnnoptimize
\`\`\`

\`--models-dir\` may contain the original repository layout (\`ncnn/*.ncnn.param\` and \`ncnn/*.ncnn.bin\`) or the flat filenames produced by Potara's Android model downloader. The destination must not already exist. On success it contains:

- \`manifest.json\`, which preserves the existing manifest and adds a separate \`ncnn_fp16_preview\` block;
- \`ncnn_fp16/\`, which contains the converted \`.ncnn.param\` and \`.ncnn.bin\` pairs.

The tool writes to a temporary staging directory and only renames it into place after every model converts, every output pair exists, and the aggregate output is smaller than the verified input. A failed conversion leaves no partial destination. The baseline \`ncnn_preview\` block and input model files are never overwritten.

## Runtime activation is deliberately separate

The current Android app still resolves the \`ncnn_preview\` block. Generating \`ncnn_fp16_preview\` does **not** change the models used by an installed build and does not itself prove numerical equivalence, inference speed, or lower device PSS. Runtime selection must be implemented and tested separately, then the new block and model files must be published to a model repository that the project is authorized to update.

Before activating the new block, compare output tensors against the baseline on the same CPU build, exercise detector/landmarker/recogniser/swapper smoke tests, and verify face identity and alignment on representative inputs. Keep the FP32 block available as a fallback. Record device, model hashes, peak PSS, sustained FPS and thermal state for any performance claim.

The smaller MobileFaceNet candidates found during this pass produce 128-D embeddings, while Potara's current ArcFace and Hyperswap pipeline uses 512-D embeddings. They are not drop-in replacements. Likewise, a lightweight landmark model must reproduce Potara's alignment contract before it can replace 2DFAN4.
