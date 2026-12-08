from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))

from optimize_ncnn_fp16 import OptimizationError, optimize_manifest


class NcnnFp16OptimizerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="potara-fp16-test-")
        self.root = Path(self.temp.name)
        self.models = self.root / "models"
        self.models.mkdir()
        self.output = self.root / "out"
        self.optimizer = self.root / "fake-ncnnoptimize"
        self.optimizer.write_text(
            "#!/usr/bin/env python3\n"
            "import pathlib, shutil, sys\n"
            "record = pathlib.Path(sys.argv[0] + '.args')\n"
            "record.write_text('\\n'.join(sys.argv[1:]))\n"
            "src_param, src_bin, dst_param, dst_bin, flag = sys.argv[1:]\n"
            "assert flag == '1'\n"
            "shutil.copyfile(src_param, dst_param)\n"
            "data = pathlib.Path(src_bin).read_bytes()\n"
            "pathlib.Path(dst_bin).write_bytes(data[:max(1, len(data)//2)])\n"
        )
        self.optimizer.chmod(0o755)
        self.param = b"7767517\n"
        self.weights = b"0123456789abcdef" * 8
        (self.models / "detector.ncnn.param").write_bytes(self.param)
        (self.models / "detector.ncnn.bin").write_bytes(self.weights)
        self.manifest = self.root / "manifest.json"
        self.manifest.write_text(json.dumps({
            "version": "1",
            "tiers": {"v68": {"files": []}},
            "ncnn_preview": {
                "note": "existing baseline model set",
                "files": [
                    self.entry("ncnn/detector.ncnn.param", self.param),
                    self.entry("ncnn/detector.ncnn.bin", self.weights),
                ],
                "bytes": len(self.param) + len(self.weights),
            },
        }))

    def tearDown(self):
        self.temp.cleanup()

    @staticmethod
    def entry(name: str, content: bytes):
        return {"name": name, "bytes": len(content), "sha256": hashlib.sha256(content).hexdigest()}

    def run_optimizer(self):
        return optimize_manifest(
            manifest_path=self.manifest,
            models_dir=self.models,
            output_dir=self.output,
            optimizer=str(self.optimizer),
        )

    def test_creates_separate_fp16_block_and_keeps_original_block_unchanged(self):
        original_manifest = self.manifest.read_text()
        result = self.run_optimizer()
        emitted = json.loads((self.output / "manifest.json").read_text())
        self.assertIn("ncnn_preview", emitted)
        self.assertEqual(self.manifest.read_text(), original_manifest)
        block = emitted["ncnn_fp16_preview"]
        self.assertEqual(block["bytes"], sum(item["bytes"] for item in block["files"]))
        self.assertTrue((self.output / "ncnn_fp16/detector.ncnn.param").is_file())
        self.assertTrue((self.output / "ncnn_fp16/detector.ncnn.bin").is_file())
        self.assertEqual(result["input_bytes"], len(self.param) + len(self.weights))
        self.assertLess(result["output_bytes"], result["input_bytes"])
        for item in block["files"]:
            content = (self.output / item["name"]).read_bytes()
            self.assertEqual(item["bytes"], len(content))
            self.assertEqual(item["sha256"], hashlib.sha256(content).hexdigest())

    def test_uses_ncnnoptimize_fp16_flag_and_expected_pair_arguments(self):
        self.run_optimizer()
        args = Path(str(self.optimizer) + ".args").read_text().splitlines()
        self.assertEqual(args[0], str(self.models / "detector.ncnn.param"))
        self.assertEqual(args[1], str(self.models / "detector.ncnn.bin"))
        self.assertEqual(Path(args[2]).parts[-2:], ("ncnn_fp16", "detector.ncnn.param"))
        self.assertEqual(Path(args[3]).parts[-2:], ("ncnn_fp16", "detector.ncnn.bin"))
        self.assertEqual(args[4], "1")

    def test_accepts_flat_model_directory_used_by_the_android_downloader(self):
        self.run_optimizer()
        self.assertTrue((self.output / "manifest.json").is_file())

    def test_rejects_source_size_or_hash_mismatch_before_running_optimizer(self):
        (self.models / "detector.ncnn.bin").write_bytes(b"corrupt weights")
        with self.assertRaisesRegex(OptimizationError, "SHA-256 mismatch|byte-size mismatch"):
            self.run_optimizer()
        self.assertFalse(Path(str(self.optimizer) + ".args").exists())
        self.assertFalse(self.output.exists())

    def test_rejects_missing_param_or_bin_pair(self):
        (self.models / "detector.ncnn.bin").unlink()
        with self.assertRaisesRegex(OptimizationError, "missing model file"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())

    def test_rejects_manifest_path_traversal(self):
        manifest = json.loads(self.manifest.read_text())
        manifest["ncnn_preview"]["files"][0]["name"] = "ncnn/../../outside.ncnn.param"
        self.manifest.write_text(json.dumps(manifest))
        with self.assertRaisesRegex(OptimizationError, "unsafe model path"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())

    def test_rejects_ambiguous_duplicate_local_filenames(self):
        manifest = json.loads(self.manifest.read_text())
        manifest["ncnn_preview"]["files"].append(
            self.entry("another/detector.ncnn.param", self.param)
        )
        self.manifest.write_text(json.dumps(manifest))
        with self.assertRaisesRegex(OptimizationError, "duplicate local filename"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())

    def test_optimizer_failure_leaves_no_partial_output_directory(self):
        self.optimizer.write_text("#!/bin/sh\nexit 23\n")
        self.optimizer.chmod(0o755)
        with self.assertRaisesRegex(OptimizationError, "ncnnoptimize failed"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())

    def test_rejects_param_shrink_when_weight_bytes_are_unchanged(self):
        self.optimizer.write_text(
            "#!/usr/bin/env python3\nimport pathlib, shutil, sys\n"
            "src_param,src_bin,dst_param,dst_bin,flag=sys.argv[1:]\n"
            "pathlib.Path(dst_param).write_bytes(pathlib.Path(src_param).read_bytes()[:1])\n"
            "shutil.copyfile(src_bin,dst_bin)\n"
        )
        self.optimizer.chmod(0o755)
        with self.assertRaisesRegex(OptimizationError, "FP16 conversion did not reduce weight bytes"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())

    def test_refuses_to_overwrite_an_existing_output_directory(self):
        self.output.mkdir()
        with self.assertRaisesRegex(OptimizationError, "output directory already exists"):
            self.run_optimizer()

    def test_rejects_output_that_is_not_smaller_than_input(self):
        self.optimizer.write_text(
            "#!/usr/bin/env python3\nimport shutil, sys\n"
            "a,b,c,d,flag=sys.argv[1:]\nshutil.copyfile(a,c)\nshutil.copyfile(b,d)\n"
        )
        self.optimizer.chmod(0o755)
        with self.assertRaisesRegex(OptimizationError, "FP16 conversion did not reduce weight bytes"):
            self.run_optimizer()
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
