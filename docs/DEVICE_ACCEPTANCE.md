# RMX5303 device acceptance

This is the physical-device gate for M1–M3. Host CI and emulator smoke do not close it.

## Build an install-safe CPU test APK

Use the manual **Build NCNN CPU Debug APK** workflow on `main`:

1. Open [the CPU APK workflow](https://github.com/samredwings/Potara_Face_Fission/actions/workflows/ncnn-cpu-apk.yml).
2. Select **Run workflow**.
3. Leave **parallel_install** enabled (it is enabled by default).
4. Start the workflow and wait for a successful run.
5. Download the artifact named `potara-face-fission-ncnn-cpu-arm64-parallel-device-debug`.
6. Extract the ZIP and install the APK named `potara-face-fission-0.9.57-dev-debug.apk` (the exact filename is also recorded in `build-info.txt`).

The parallel-install build uses application ID `com.facefusion.mobile.dev.debug`; the existing debug app uses `com.facefusion.mobile.debug`. The workflow verifies the APK application ID before upload. Install the new app alongside the existing one. **Do not uninstall the existing app** to install this test build.

The debug workflow does not use the persistent release keystore. Treat its APK as an independent test install, not as an update to another installation with the same package ID. The separate developer package avoids package/signature replacement and preserves the existing app's private model files and settings. The new app has its own private storage, so it may need to download its model files again; ensure enough free storage and use Wi-Fi.

This first acceptance pass is CPU/NCNN ARM64: Vulkan OFF, OpenMP ON, QNN OFF. Do not interpret it as QNN or Vulkan validation.

## Record the test environment

Before testing, record:

- Device: realme RMX5303
- Android version/build
- App version, application ID, commit SHA and APK SHA-256 from the app's bug report and artifact `build-info.txt`
- Free storage before model download
- Model inventory and whether all models loaded successfully
- Input video's duration, resolution, frame rate, codec and file size

Use the same long input video that previously triggered **“video encoder did not finish finalizing within 60 seconds”**. Keep the original file unchanged between comparisons.

## Test sequence

### 1. Install and native initialization

- Install the extracted parallel-install APK without removing the existing app.
- Launch it and confirm the reported version/package match the artifact.
- Download/load the required models.
- Run a still-image swap first; verify that the saved output opens and looks correct.

### 2. M1 face assignment

- Load a still image with at least two detectable people.
- Detect faces and explicitly assign different source faces.
- Save assignments and confirm they become locked.
- Use **Swap Now** and save the result.
- Confirm no selection or source change silently reassigns a person.

### 3. M2 video finalization

- Load the same multi-person assignments and the previously failing long video.
- Start the swap and record total conversion time and the finalization phase.
- Confirm the output MP4 exists, has a plausible non-zero size and duration, opens in the gallery/player, and plays through to the end.
- Record whether finalization exceeded or hit the application's 60-second failure threshold.
- Repeat once only after the first run completes and the app returns to idle.

### 4. Pause, resume and hard cancel

- Start a video job and Pause while frames are being processed.
- Confirm progress stops advancing, then Resume and confirm it continues.
- Start another job and Cancel while native frame work is active.
- Confirm terminal state is CANCELLED, no final MP4 is exposed, the partial segment is discarded, progress/notification clears, and the app returns to idle.
- Immediately start a new job and confirm it completes; this checks that codec/resource cleanup did not poison the next job.

### 5. Diagnostics and output verification

Attach the app-generated bug report and, when available, the encoder log. Include:

- The exact step that failed and the last visible progress/finalization message
- Elapsed conversion and finalization times
- Whether the output file exists, its size and duration, and whether it plays to the end
- FPS, PSS/memory and thermal readings if the app/device exposes them
- Whether Pause/Resume, Cancel and the subsequent new job passed

Do not mark the device gate passed from APK build success alone.

## Acceptance criteria

| Area | Pass condition |
|---|---|
| M1 still assignment | Explicit multi-person mappings save, lock, swap and produce a valid still output |
| Encoder finalization | The formerly failing long video finalizes without the 60-second timeout and produces a playable MP4 |
| Pause/Resume | Processing pauses and resumes without losing progress or corrupting output |
| Hard cancel | State is CANCELLED, no partial final output remains, and resources/notifications are released |
| Recovery | A new video job succeeds immediately after cancellation |
| Evidence | Build identity, device/OS, input metadata, timings and bug report are recorded |

If any criterion fails, keep M1–M3 device acceptance open and attach the bug report. Do not make another speculative encoder change without the corresponding log evidence.
