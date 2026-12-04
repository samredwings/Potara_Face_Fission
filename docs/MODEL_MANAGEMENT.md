# Model management

## Sources and integrity

Model weights are downloaded separately; they are not checked into this repository or bundled in the APK source snapshot. ModelDownloader and manifest metadata provide expected files and SHA-256 checks. Treat a filename or successful network transfer as insufficient: the manifest hash must match before a model is considered ready.

Use the in-app Model Manager for supported downloads and verify status before inference. Keep sufficient free storage for the downloaded file and temporary processing allocations. Do not rename a model to satisfy a missing-path message; inspect the manifest/backend mapping and expected filename.

## Backend split

- NCNN CPU is the current fallback and the only backend used in the reported CPU-only build.
- QNN staging/runtime depends on Qualcomm's proprietary SDK. QNN_SDK_ROOT was empty in this workspace, so QNN runtime behavior is not claimed.
- Device-tier rejection is centralized in ModelPaths; do not add per-screen model lists.

## Licence boundary

The model families have different licences, including GPL-3.0, MIT, Non-Commercial, ResearchRAIL and Qwen Research License. Converted NCNN weights do not acquire a new licence from conversion. Check LICENSE_AUDIT.md and the original model card before bundling, redistribution or commercial use.

## Optional hosted BFS

BFS is not a local model download. It sends user images to a Hugging Face Space only after explicit confirmation. The app pins Space revision eae055aaafa6f4f0c0bea9b1e02975c3f2882092 and fails closed on revision drift before creating upload copies. Review source, model terms and Gradio schema before updating that pin.
