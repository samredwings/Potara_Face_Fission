"""Regression checks for adaptive CPU-only inference on low-memory phones."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffnn_ncnn.cpp"
MODEL_PATHS = ROOT / "app/src/main/java/com/potara/facefission/ModelPaths.kt"


class CpuFallbackProfileTests(unittest.TestCase):
    def test_cpu_inference_uses_a_bounded_adaptive_thread_count(self):
        source = CPP.read_text(encoding="utf-8")
        self.assertIn("cpuThreadCount(g_lowMem)", source)
        self.assertIn("std::thread::hardware_concurrency()", source)
        self.assertIn("lowMemory ? 2 : 4", source)
        self.assertIn("ncnn::set_cpu_powersave(2)", source)
        self.assertIn("ncnn::get_big_cpu_count()", source)
        self.assertIn("ncnn::set_omp_num_threads(selectedThreads)", source)

    def test_low_memory_auto_profile_covers_eight_gib_class_devices(self):
        source = MODEL_PATHS.read_text(encoding="utf-8")
        self.assertIn("am.isLowRamDevice", source)
        self.assertIn("8L * 1024 * 1024 * 1024", source)

    def test_cpu_without_vulkan_stays_on_cpu_without_gpu_probe(self):
        source = CPP.read_text(encoding="utf-8")
        self.assertIn("m->gpu = wantGpu && g_vulkan", source)
        self.assertIn("if (wantGpu && g_vulkan", source)
        self.assertIn("g_policy != GpuPolicy::Off && ncnn::get_gpu_count() > 0", source)


if __name__ == "__main__":
    unittest.main()
