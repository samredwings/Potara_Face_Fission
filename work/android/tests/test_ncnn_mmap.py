from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp"
BACKEND = CPP / "ffnn_ncnn.cpp"
MAPPED_TEST = ROOT / "tests/ffnn_mapped_file_test.cpp"


class NcnnMappedWeightsTests(unittest.TestCase):
    def test_mapped_file_raii_handles_valid_and_invalid_model_files(self):
        compiler = shutil.which("c++") or shutil.which("g++") or shutil.which("clang++")
        self.assertIsNotNone(compiler, "a C++ compiler is required for the mapped-file test")
        with tempfile.TemporaryDirectory(prefix="potara-mmap-") as temp_dir:
            binary = Path(temp_dir) / "ffnn_mapped_file_test"
            subprocess.run(
                [
                    compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror",
                    "-I", str(CPP), str(MAPPED_TEST), "-o", str(binary),
                ],
                check=True,
                capture_output=True,
                text=True,
            )
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

    def test_ncnn_net_is_destroyed_before_its_mapped_weight_storage(self):
        source = BACKEND.read_text(encoding="utf-8")
        owner = re.search(r"struct LoadedNet\s*\{(?P<body>.*?)\n\};", source, re.S)
        self.assertIsNotNone(owner, "mapped weight ownership must be explicit")
        body = owner.group("body")
        self.assertLess(
            body.index("MappedFile weights"),
            body.index("ncnn::Net net"),
            "C++ destroys members in reverse declaration order, so Net must precede mapping teardown",
        )

    def test_model_load_uses_a_bounded_memory_reader_not_the_path_loader(self):
        source = BACKEND.read_text(encoding="utf-8")
        self.assertIn("ncnn::DataReaderFromMemory reader", source)
        self.assertIn("loaded.net.load_model(reader)", source)
        self.assertIn("loaded.weights.openReadOnly", source)
        self.assertNotIn('net.load_model((base + "bin").c_str())', source)

    def test_gpu_agreement_probe_keeps_both_mappings_alive_through_inference(self):
        source = BACKEND.read_text(encoding="utf-8")
        self.assertIn("LoadedNet gpuNet, cpuNet;", source)
        self.assertIn("openNet(gpuNet,", source)
        self.assertIn("openNet(cpuNet,", source)
        self.assertIn("runOne(gpuNet.net,", source)
        self.assertIn("runOne(cpuNet.net,", source)


if __name__ == "__main__":
    unittest.main()
