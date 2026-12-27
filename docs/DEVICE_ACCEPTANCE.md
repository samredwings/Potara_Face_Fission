# RMX5303 device acceptance

This is the physical-device gate for M1–M3. Host CI and emulator smoke do not close it.

## Build an install-safe CPU test APK

The **Build NCNN CPU Debug APK** workflow now produces the isolated developer package automatically for pushes to `main` that touch the workflow or `work/android/**`. This is the preferred route; no manual dispatch is needed after a code/test push.

1. Open [the CPU APK workflow](https://github.com/samredwings/Potara_Face_Fission/actions/workflows/ncnn-cpu-apk.yml).
2. Select the latest successful run on `main` whose commit contains the encoder fix and the current workflow.
3. Download the artifact named `potara-face-fission-ncnn-cpu-arm64-parallel-device-debug`.
4. Extract the ZIP and install the APK named in `build-info.txt`.

The automatic push build sets `PARALLEL_INSTALL=true`, adds `-PdevBuild=true`, and verifies application ID `com.facefusion.mobile.dev.debug` before upload. A manual **Run workflow** dispatch also defaults `parallel_install=true`; explicitly turning it off builds the ordinary `com.facefusion.mobile.debug` identity instead.

The existing debug app uses application ID `com.facefusion.mobile.debug`. Install the parallel developer build alongside it. **Do not uninstall the existing app** to install this test build.

The debug workflow does not use the persistent release keystore. Treat its APK as an independent test install, not as an update to another installation with the same package ID. The separate developer package preserves the existing app's private model files and settings. The new app has its own private storage, so it may need to download its model files again; ensure enough free storage and use Wi-Fi.

This first acceptance pass is CPU/NCNN ARM64: Vulkan OFF, OpenMP ON, QNN OFF. Do not interpret it as QNN or Vulkan validation.

## Current verified CPU candidate (2026-12-27)

- Source commit: `c9c925d57bd88603d859ee45b192f96ef588edec`
- Artifact: `potara-face-fission-ncnn-cpu-arm64-parallel-device-debug` (ID `17933822754`)
- APK: `potara-face-fission-0.9.57-dev-debug.apk`
- Package: `com.facefusion.mobile.dev.debug` (safe to install alongside `com.facefusion.mobile.debug`)
- APK SHA-256: `7457bf0b808df1006fea0c2f75d5695990b9faf80fbf33736b38abf495df73cf`
- Artifact ZIP SHA-256: `4db51da8b549342f6909e9251f757764540fec958df23bd1f4b4db33f900cff9`
- Build: NCNN ARM64 CPU, OpenMP ON, Vulkan OFF, QNN OFF.
- These values were cross-checked against the GitHub Actions verification log and downloaded artifact. They do not close the physical-device gate.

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
