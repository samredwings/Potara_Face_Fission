# Potara Android device benchmark

This protocol measures the current CPU tracker on the physical Android target. It
collects device/process telemetry but does not change app settings or claim a speedup.

## A/B definition

Use the same target clip, source face, output size/FPS, swapper, enhancement settings,
and model/backend for both variants:

- **Fixed baseline:** set `trackPeriod = 0` / Fast Video Off (tracking is disabled, so
  the detector runs on every frame).
- **Adaptive candidate:** set `trackPeriod = 4` (adaptive policy may reduce detector
  frequency only when landmark confidence and motion permit it; four is the caller's
  upper bound).

Keep all other options unchanged. The adaptive policy still forces fresh detections for
multi-face, reference-face, per-person assignment, and explicit lip-reference modes; use
the supported single-largest-face workflow for this A/B test.

## Capture

From a host with Android platform-tools installed and USB debugging authorized:

```sh
cd work/android
./tools/capture_device_benchmark.sh --label fixed-track0
# Start the matching Potara video swap manually; Ctrl-C after it completes.
./tools/capture_device_benchmark.sh --label adaptive-track4
# Repeat each variant at least three times, alternating order where practical.
```

For a release build, pass its application ID with `--package`. Use `--serial` when more
than one device is connected. Each run creates a timestamped directory under
`work/android/benchmark-results/` (ignored by git) with:

- `device.txt`: model, Android version, build fingerprint and initial battery state.
- `logcat.txt`: complete device logcat for correlating job start/end and native stage logs.
- `telemetry.txt`: periodic process CPU (`top`), PSS (`dumpsys meminfo`), thermal service,
  and battery temperature/voltage snapshots.

The capture starts before the app run. Stop it only after the app reports completion.

## Control the experiment

1. Use the same physical device and the same local model files/backend.
2. Start each trial near the same battery level; disconnect the charger and disable
   battery saver. Record ambient conditions if they differ.
3. Allow the device to return to a comparable cool/idle state between trials.
4. Run one warm-up trial per variant and exclude it from the comparison.
5. Complete at least three measured trials per variant. Alternate A/B order to reduce
   thermal/order bias; do not run all A trials before all B trials.
6. Verify output duration/frame count and inspect the same representative frames for
   identity consistency, missed faces and visible artifacts.
7. Record app-reported average FPS and native `ms/frame` stage timings from the logcat
   or exported bug report. Use the telemetry snapshots to compare CPU, PSS and thermal
   state over the full run, not just the final sample.

## Report

For each variant report median and range across measured trials for:

- completed frames, elapsed time and average output FPS;
- native detect, landmark, recognise, swap, enhance and edit ms/frame;
- process CPU and PSS (peak observed sample, plus run profile);
- thermal status/temperature trend and battery temperature;
- failed frames, cancellation/errors and identity/visual quality findings.

A candidate is not accepted on FPS alone. Reject it if identity consistency, missed-face
rate, output integrity, PSS, or sustained thermal behavior regresses materially. No
physical-device measurements are checked into this repository until a real device run
has actually been performed.
