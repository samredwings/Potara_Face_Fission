#!/usr/bin/env bash
# Capture Android device/process telemetry while a Potara benchmark run is active.
# Start this script, run the chosen in-app preset, then press Ctrl-C after completion.
set -euo pipefail

usage() {
  cat <<'USAGE'
Usage: capture_device_benchmark.sh --label NAME [--package ID] [--serial SERIAL]
                                  [--interval SECONDS] [--output DIR]

Example:
  ./tools/capture_device_benchmark.sh --label fixed-track1 --package com.facefusion.mobile.debug

The script does not change app settings or start a swap. Start the run manually in
Potara after capture begins; stop capture with Ctrl-C when the run has completed.
USAGE
}

PACKAGE="com.facefusion.mobile.debug"
SERIAL=""
LABEL=""
INTERVAL=5
OUT_ROOT="benchmark-results"
while (($#)); do
  case "$1" in
    --package) PACKAGE="${2:?missing package}"; shift 2 ;;
    --serial) SERIAL="${2:?missing serial}"; shift 2 ;;
    --label) LABEL="${2:?missing label}"; shift 2 ;;
    --interval) INTERVAL="${2:?missing interval}"; shift 2 ;;
    --output) OUT_ROOT="${2:?missing output directory}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

[[ -n "$LABEL" ]] || { echo "--label is required" >&2; usage >&2; exit 2; }
[[ "$INTERVAL" =~ ^[1-9][0-9]*$ ]] || { echo "--interval must be a positive integer" >&2; exit 2; }
command -v adb >/dev/null || { echo "adb not found; install Android platform-tools" >&2; exit 1; }
ADB=(adb)
[[ -z "$SERIAL" ]] || ADB+=( -s "$SERIAL" )
"${ADB[@]}" get-state >/dev/null

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="$OUT_ROOT/${STAMP}_${LABEL}"
mkdir -p "$OUT"

{
  echo "label=$LABEL"
  echo "package=$PACKAGE"
  echo "host_started_utc=$STAMP"
  echo "capture_interval_seconds=$INTERVAL"
  echo "device_model=$("${ADB[@]}" shell getprop ro.product.model | tr -d '\r')"
  echo "device_manufacturer=$("${ADB[@]}" shell getprop ro.product.manufacturer | tr -d '\r')"
  echo "android_release=$("${ADB[@]}" shell getprop ro.build.version.release | tr -d '\r')"
  echo "android_sdk=$("${ADB[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "build_fingerprint=$("${ADB[@]}" shell getprop ro.build.fingerprint | tr -d '\r')"
  echo "battery_initial:"
  "${ADB[@]}" shell dumpsys battery
} > "$OUT/device.txt"

"${ADB[@]}" logcat -c
"${ADB[@]}" logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT_PID=$!
cleanup() {
  kill "$LOGCAT_PID" 2>/dev/null || true
  wait "$LOGCAT_PID" 2>/dev/null || true
  echo "capture_stopped_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)" >> "$OUT/device.txt"
  echo "Saved benchmark capture: $OUT"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

echo "Capture started: $OUT"
echo "Now run the benchmark in Potara. Press Ctrl-C after the run finishes."

while true; do
  NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  PID="$("${ADB[@]}" shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
  {
    echo "===== sample_utc=$NOW package_pid=${PID:-not_running} ====="
    if [[ -n "$PID" ]]; then
      "${ADB[@]}" shell top -b -n 1 -p "$PID" 2>&1 || true
      "${ADB[@]}" shell dumpsys meminfo "$PACKAGE" 2>&1 || true
    else
      echo "Potara process is not running; waiting for it to start."
    fi
    echo "--- thermalservice ---"
    "${ADB[@]}" shell dumpsys thermalservice 2>&1 || true
    echo "--- battery ---"
    "${ADB[@]}" shell dumpsys battery 2>&1 | grep -E 'level:|temperature:|voltage:|status:|health:' || true
    echo
  } >> "$OUT/telemetry.txt"
  sleep "$INTERVAL"
done
