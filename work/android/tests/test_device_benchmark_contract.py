from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "tools/capture_device_benchmark.sh"
DOC = ROOT.parents[1] / "docs/DEVICE_BENCHMARK.md"
POLICY = ROOT / "app/src/main/cpp/fftrack_policy.h"


class DeviceBenchmarkContractTests(unittest.TestCase):
    def test_capture_script_has_valid_bash_syntax(self):
        result = subprocess.run(["bash", "-n", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_capture_collects_cpu_memory_thermal_and_battery_telemetry(self):
        script = SCRIPT.read_text()
        for required in (
            "dumpsys meminfo", "dumpsys thermalservice", "dumpsys battery",
            "top -b -n 1", "logcat -v threadtime", "ro.build.fingerprint",
            "--package", "--serial", "--interval", "--label",
        ):
            self.assertIn(required, script)

    def test_benchmark_compares_fixed_every_frame_to_bounded_adaptive_tracking(self):
        doc = DOC.read_text()
        policy = POLICY.read_text()
        self.assertIn("`trackPeriod = 0`", doc)
        self.assertIn("`trackPeriod = 4`", doc)
        self.assertIn("adaptivePeriod(", policy)
        self.assertIn("std::min(requested, 8)", policy)
        self.assertIn("detector runs on every frame", doc)

    def test_capture_does_not_mutate_app_configuration(self):
        script = SCRIPT.read_text()
        self.assertNotIn("am start", script)
        self.assertNotIn("settings put", script)
        self.assertNotIn("input tap", script)


if __name__ == "__main__":
    unittest.main()
