import pathlib
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
CPP = ROOT / "work/android/app/src/main/cpp"


class AdaptiveTrackPolicyTests(unittest.TestCase):
    def test_pipeline_uses_adaptive_period_without_relaxing_multi_face_gates(self):
        source = (CPP / "ffpipe.cpp").read_text(encoding="utf-8")
        self.assertIn("fftrack::adaptivePeriod(", source)
        self.assertIn("tr.landmarkScore", source)
        self.assertIn("tr.normalizedMotion", source)
        self.assertIn("fftrack::normalizedLandmarkMotion(tr.lm68, f.landmark68)", source)
        self.assertIn("!cfg.swapLargestOnly || p_->haveReference ||", source)
        self.assertIn("p_->assignEnabled || hasLipReferences", source)
        self.assertIn("trackPeriod > 0 && !noTrack && !boxesOnly && !needsFreshDetection", source)

    def test_period_expands_only_for_confident_stable_tracks_and_never_exceeds_request(self):
        source = r'''#include <cassert>
#include "fftrack_policy.h"
int main() {
  using fftrack::adaptivePeriod;
  float previous[136]{};
  float current[136]{};
  for (int i = 0; i < 68; ++i) {
    previous[2 * i] = static_cast<float>(i % 10) * 10.0f;
    previous[2 * i + 1] = static_cast<float>(i / 10) * 10.0f;
    current[2 * i] = previous[2 * i];
    current[2 * i + 1] = previous[2 * i + 1];
  }
  assert(fftrack::normalizedLandmarkMotion(previous, current) == 0.0f);
  for (int i = 0; i < 68; ++i) current[2 * i] += 2.0f;
  assert(fftrack::normalizedLandmarkMotion(previous, current) > 0.022f);
  assert(fftrack::normalizedLandmarkMotion(previous, current) < 0.023f);
  current[0] = __builtin_nanf("");
  assert(!__builtin_isfinite(fftrack::normalizedLandmarkMotion(previous, current)));

  assert(adaptivePeriod(0, 0.99f, 0.0f) == 0);
  assert(adaptivePeriod(4, 0.99f, 0.01f) == 4);
  assert(adaptivePeriod(12, 0.99f, 0.01f) == 8);
  assert(adaptivePeriod(8, 0.92f, 0.02f) == 2);
  assert(adaptivePeriod(8, 0.99f, 0.06f) == 2);
  assert(adaptivePeriod(8, 0.89f, 0.0f) == 1);
  assert(adaptivePeriod(8, 0.99f, 0.10f) == 1);
  assert(adaptivePeriod(8, 0.99f, -1.0f) == 1);
  return 0;
}'''
        with tempfile.TemporaryDirectory(prefix="potara-track-policy-") as temp:
            src = pathlib.Path(temp) / "policy.cpp"
            binary = pathlib.Path(temp) / "policy"
            src.write_text(source)
            subprocess.run(["c++", "-std=c++17", "-Wall", "-Wextra", "-Werror",
                            "-I", str(CPP), str(src), "-o", str(binary)], check=True)
            subprocess.run([str(binary)], check=True)


if __name__ == "__main__":
    unittest.main()
