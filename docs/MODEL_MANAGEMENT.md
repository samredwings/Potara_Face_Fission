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

## Shared-storage backup and restore

The app keeps its active model files in app-specific external storage so the native runtime can open them by filesystem path. Android removes that app-specific directory on uninstall; normal in-place app updates do not require the user to download the weights again.

In Settings, **Export model backup** copies installed model files to a folder selected through Android's Storage Access Framework. This is a backup copy, not a change to the live model directory. After reinstalling the app, select **Import downloaded models** and choose the backed-up files. Import stages the selected files and checks each exact filename, expected size and SHA-256 against the hosted manifest before making it available to the local runtime. The model weights themselves are copied from the backup; they are not downloaded again. The manifest still needs to be available for integrity verification.

Choose a folder with enough free space for all installed model weights. Export leaves existing files untouched; same-name files are skipped when their sizes match and reported as conflicts when their sizes differ. A failed partial copy is removed when the selected storage provider supports document deletion.
