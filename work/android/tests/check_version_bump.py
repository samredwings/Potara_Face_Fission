#!/usr/bin/env python3
"""Enforce one-step SemVer and Android versionCode bumps for every APK build."""

from __future__ import annotations

import argparse
import re
import subprocess
from pathlib import Path
from typing import Tuple

GRADLE_PATH = "work/android/app/build.gradle.kts"
VERSION_CODE_RE = re.compile(r"(?m)^\\s*versionCode\\s*=\\s*(\\d+)\\s*$")
VERSION_NAME_RE = re.compile(
    r'(?m)^\\s*versionName\\s*=\\s*"([0-9]+\\.[0-9]+\\.[0-9]+)\\$variantTag"'
)


def parse_identity(contents: str) -> tuple[Tuple[int, int, int], int]:
    code_match = VERSION_CODE_RE.search(contents)
    name_match = VERSION_NAME_RE.search(contents)
    if not code_match or not name_match:
        raise ValueError("Could not parse versionCode/versionName from app/build.gradle.kts")
    version = tuple(int(part) for part in name_match.group(1).split("."))
    return version, int(code_match.group(1))


def validate_bump(
    old_version: Tuple[int, int, int],
    old_code: int,
    new_version: Tuple[int, int, int],
    new_code: int,
) -> None:
    if new_code != old_code + 1:
        raise ValueError(
            f"versionCode must increment by exactly one ({old_code} -> {old_code + 1}); got {new_code}"
        )

    major, minor, patch = old_version
    permitted = {
        (major, minor, patch + 1): "patch",
        (major, minor + 1, 0): "minor",
        (major + 1, 0, 0): "major",
    }
    if new_version not in permitted:
        allowed = ", ".join(
            f"{kind}={'.'.join(map(str, version))}"
            for version, kind in permitted.items()
        )
        raise ValueError(
            f"Version must advance exactly one SemVer tier from "
            f"{'.'.join(map(str, old_version))}; permitted: {allowed}; "
            f"got {'.'.join(map(str, new_version))}"
        )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-ref", required=True, help="Git ref containing the previous APK identity")
    args = parser.parse_args()

    base_text = subprocess.check_output(
        ["git", "show", f"{args.base_ref}:{GRADLE_PATH}"], text=True
    )
    head_text = Path(GRADLE_PATH).read_text(encoding="utf-8")
    old_version, old_code = parse_identity(base_text)
    new_version, new_code = parse_identity(head_text)
    validate_bump(old_version, old_code, new_version, new_code)
    print(
        "APK version bump valid: "
        f"{'.'.join(map(str, old_version))} -> {'.'.join(map(str, new_version))}; "
        f"versionCode {old_code} -> {new_code}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
