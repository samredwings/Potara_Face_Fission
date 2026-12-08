#!/usr/bin/env python3
"""Build a separately named FP16 NCNN model block from a verified source manifest."""
from __future__ import annotations

import argparse
import copy
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path, PurePosixPath
from typing import Any


class OptimizationError(RuntimeError):
    """Raised when model inputs or optimizer outputs cannot be trusted."""


_SHA256 = re.compile(r"^[0-9a-fA-F]{64}$")
_SAFE_PATH = re.compile(r"^[A-Za-z0-9._/-]+$")


def _entry_path(name: Any) -> PurePosixPath:
    if not isinstance(name, str) or not _SAFE_PATH.fullmatch(name):
        raise OptimizationError(f"unsafe model path: {name!r}")
    path = PurePosixPath(name)
    if path.is_absolute() or path.as_posix() != name or any(
        part in ("", ".", "..") for part in path.parts
    ):
        raise OptimizationError(f"unsafe model path: {name!r}")
    if not name.endswith((".ncnn.param", ".ncnn.bin")):
        raise OptimizationError(f"manifest entry is not an NCNN param/bin file: {name}")
    return path


def _source_file(models_root: Path, remote_path: PurePosixPath) -> Path:
    candidates = (models_root.joinpath(*remote_path.parts), models_root / remote_path.name)
    try:
        root = models_root.resolve(strict=True)
    except OSError as exc:
        raise OptimizationError(f"models directory is unavailable: {models_root}") from exc
    for candidate in candidates:
        if not candidate.exists():
            continue
        resolved = candidate.resolve(strict=True)
        if not resolved.is_relative_to(root):
            raise OptimizationError(f"model path escapes models directory: {remote_path}")
        if not resolved.is_file():
            raise OptimizationError(f"model path is not a regular file: {remote_path}")
        return resolved
    raise OptimizationError(f"missing model file: {remote_path}")


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _verified_entry(entry: Any, models_root: Path) -> tuple[PurePosixPath, Path, int, str]:
    if not isinstance(entry, dict):
        raise OptimizationError("each manifest file entry must be an object")
    remote_path = _entry_path(entry.get("name"))
    expected_size = entry.get("bytes")
    expected_hash = entry.get("sha256")
    if not isinstance(expected_size, int) or isinstance(expected_size, bool) or expected_size <= 0:
        raise OptimizationError(f"invalid byte size in manifest for {remote_path}")
    if not isinstance(expected_hash, str) or not _SHA256.fullmatch(expected_hash):
        raise OptimizationError(f"invalid SHA-256 in manifest for {remote_path}")
    source = _source_file(models_root, remote_path)
    actual_size = source.stat().st_size
    if actual_size != expected_size:
        raise OptimizationError(
            f"byte-size mismatch for {remote_path}: manifest {expected_size}, actual {actual_size}"
        )
    actual_hash = _sha256_file(source)
    if actual_hash.lower() != expected_hash.lower():
        raise OptimizationError(f"SHA-256 mismatch for {remote_path}")
    return remote_path, source, actual_size, actual_hash


def optimize_manifest(
    *,
    manifest_path: Path,
    models_dir: Path,
    output_dir: Path,
    optimizer: str = "ncnnoptimize",
    source_block: str = "ncnn_preview",
    output_block: str = "ncnn_fp16_preview",
) -> dict[str, int]:
    """Verify, optimize and atomically write one additional manifest block.

    The source block and source model files are never modified. The output block uses
    ncnn_fp16/<basename> paths so it can coexist with the existing FP32 set.
    """
    manifest_path = Path(manifest_path)
    models_dir = Path(models_dir)
    output_dir = Path(output_dir)
    try:
        document = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        raise OptimizationError(f"cannot read manifest: {exc}") from exc
    if not isinstance(document, dict):
        raise OptimizationError("manifest root must be a JSON object")
    source = document.get(source_block)
    if not isinstance(source, dict) or not isinstance(source.get("files"), list):
        raise OptimizationError(f"manifest has no valid {source_block!r} files block")
    if output_block in document:
        raise OptimizationError(f"manifest already contains output block {output_block!r}")
    if not source["files"]:
        raise OptimizationError(f"source block {source_block!r} contains no files")

    verified: dict[str, tuple[Path, int, str]] = {}
    local_names: set[str] = set()
    for raw_entry in source["files"]:
        remote_path, local_path, size, digest = _verified_entry(raw_entry, models_dir)
        if remote_path.name in local_names:
            raise OptimizationError(f"duplicate local filename in manifest: {remote_path.name}")
        local_names.add(remote_path.name)
        verified[remote_path.as_posix()] = (local_path, size, digest)

    pairs: dict[str, dict[str, str]] = {}
    for remote_name in verified:
        if remote_name.endswith(".ncnn.param"):
            stem, kind = remote_name[:-len(".ncnn.param")], "param"
        else:
            stem, kind = remote_name[:-len(".ncnn.bin")], "bin"
        pairs.setdefault(stem, {})[kind] = remote_name
    if not pairs or any(set(pair) != {"param", "bin"} for pair in pairs.values()):
        incomplete = [stem for stem, pair in pairs.items() if set(pair) != {"param", "bin"}]
        raise OptimizationError(f"NCNN model files must form param/bin pairs: {incomplete}")

    executable = shutil.which(optimizer) if os.path.sep not in optimizer else optimizer
    if not executable or not Path(executable).is_file():
        raise OptimizationError(f"ncnnoptimize executable not found: {optimizer}")
    if output_dir.exists() or output_dir.is_symlink():
        raise OptimizationError(f"output directory already exists: {output_dir}")
    output_parent = output_dir.parent
    output_parent.mkdir(parents=True, exist_ok=True)
    staging = Path(tempfile.mkdtemp(prefix=".ncnn-fp16-", dir=output_parent))
    output_files: list[dict[str, Any]] = []
    input_bytes = sum(size for _, size, _ in verified.values())
    input_weight_bytes = sum(
        size for name, (_, size, _) in verified.items() if name.endswith(".ncnn.bin")
    )
    output_bytes = 0
    output_weight_bytes = 0

    try:
        optimized_dir = staging / "ncnn_fp16"
        optimized_dir.mkdir()
        for stem in sorted(pairs):
            pair = pairs[stem]
            input_param = verified[pair["param"]][0]
            input_bin = verified[pair["bin"]][0]
            output_param = optimized_dir / Path(pair["param"]).name
            output_bin = optimized_dir / Path(pair["bin"]).name
            command = [
                str(executable), str(input_param), str(input_bin),
                str(output_param), str(output_bin), "1",
            ]
            try:
                completed = subprocess.run(command, capture_output=True, text=True, check=False)
            except OSError as exc:
                raise OptimizationError(f"cannot execute ncnnoptimize: {exc}") from exc
            if completed.returncode != 0:
                detail = (completed.stderr or completed.stdout).strip()
                raise OptimizationError(
                    f"ncnnoptimize failed for {Path(pair['param']).name} "
                    f"(exit {completed.returncode}): {detail[:1000]}"
                )
            for kind, out_path in (("param", output_param), ("bin", output_bin)):
                if not out_path.is_file() or out_path.stat().st_size <= 0:
                    raise OptimizationError(
                        f"ncnnoptimize did not produce a valid {kind} file: {out_path.name}"
                    )
                size = out_path.stat().st_size
                output_bytes += size
                if kind == "bin":
                    output_weight_bytes += size
                output_files.append({
                    "name": f"ncnn_fp16/{out_path.name}",
                    "bytes": size,
                    "sha256": _sha256_file(out_path),
                })

        # Parameter graphs can shrink during ordinary NCNN fusion even when no weight
        # precision changes. Do not mistake that small graph-only delta for FP16 savings.
        if output_weight_bytes >= input_weight_bytes:
            raise OptimizationError(
                "FP16 conversion did not reduce weight bytes: "
                f"{input_weight_bytes} -> {output_weight_bytes}; "
                "the source weights may already use FP16 storage"
            )

        output_document = copy.deepcopy(document)
        output_document[output_block] = {
            "note": (
                f"Separately staged FP16 NCNN export generated from {source_block} by "
                "work/android/tools/optimize_ncnn_fp16.py using ncnnoptimize flag 1. "
                "Validate graph outputs and device performance before runtime selection."
            ),
            "files": output_files,
            "bytes": output_bytes,
        }
        (staging / "manifest.json").write_text(
            json.dumps(output_document, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        os.replace(staging, output_dir)
        return {
            "models": len(pairs),
            "files": len(output_files),
            "input_bytes": input_bytes,
            "output_bytes": output_bytes,
            "input_weight_bytes": input_weight_bytes,
            "output_weight_bytes": output_weight_bytes,
        }
    except Exception:
        shutil.rmtree(staging, ignore_errors=True)
        raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, required=True, help="source repository manifest.json")
    parser.add_argument(
        "--models-dir", type=Path, required=True,
        help="downloaded NCNN files (nested repository paths or flat app model directory)",
    )
    parser.add_argument(
        "--output-dir", type=Path, required=True,
        help="new directory for manifest.json and ncnn_fp16/ model pairs",
    )
    parser.add_argument("--optimizer", default="ncnnoptimize", help="ncnnoptimize executable path or PATH name")
    parser.add_argument("--source-block", default="ncnn_preview", help="input manifest block")
    parser.add_argument("--output-block", default="ncnn_fp16_preview", help="new manifest block name")
    args = parser.parse_args()
    try:
        result = optimize_manifest(
            manifest_path=args.manifest,
            models_dir=args.models_dir,
            output_dir=args.output_dir,
            optimizer=args.optimizer,
            source_block=args.source_block,
            output_block=args.output_block,
        )
    except OptimizationError as exc:
        parser.error(str(exc))
    print(json.dumps(result, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
