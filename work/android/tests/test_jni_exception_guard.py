from __future__ import annotations

import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffjni.cpp"
GUARD_TEST = ROOT / "tests/ffjni_guard_test.cpp"


def jni_export_bodies(source: str):
    declaration = re.compile(r"JNIEXPORT\s+\w+\s+JNICALL\s+(\w+)\s*\(")
    for match in declaration.finditer(source):
        opening = source.find("{", match.end())
        if opening < 0:
            raise AssertionError(f"missing body for {match.group(1)}")
        depth = 0
        state = "code"
        escaped = False
        index = opening
        while index < len(source):
            char = source[index]
            nxt = source[index + 1] if index + 1 < len(source) else ""
            if state == "line_comment":
                if char == "\n":
                    state = "code"
            elif state == "block_comment":
                if char == "*" and nxt == "/":
                    state = "code"
                    index += 1
            elif state in ("string", "char"):
                if escaped:
                    escaped = False
                elif char == "\\":
                    escaped = True
                elif (state == "string" and char == '"') or (
                    state == "char" and char == "'"
                ):
                    state = "code"
            else:
                if char == "/" and nxt == "/":
                    state = "line_comment"
                    index += 1
                elif char == "/" and nxt == "*":
                    state = "block_comment"
                    index += 1
                elif char == '"':
                    state = "string"
                elif char == "'":
                    state = "char"
                elif char == "{":
                    depth += 1
                elif char == "}":
                    depth -= 1
                    if depth == 0:
                        yield match.group(1), source[opening + 1 : index]
                        break
            index += 1
        else:
            raise AssertionError(f"unterminated body for {match.group(1)}")


class JniExceptionGuardTests(unittest.TestCase):
    def test_guard_helper_catches_native_exceptions_and_preserves_fallbacks(self):
        compiler = shutil.which("c++") or shutil.which("g++") or shutil.which("clang++")
        self.assertIsNotNone(compiler, "a C++ compiler is required for the native guard test")
        with tempfile.TemporaryDirectory(prefix="potara-jni-guard-") as temp_dir:
            binary = Path(temp_dir) / "ffjni_guard_test"
            subprocess.run(
                [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(GUARD_TEST), "-o", str(binary)],
                check=True,
                capture_output=True,
                text=True,
            )
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

    def test_every_jni_export_is_wrapped_by_the_exception_guard(self):
        source = CPP.read_text(encoding="utf-8")
        exports = list(jni_export_bodies(source))
        self.assertGreaterEqual(len(exports), 50)
        unguarded = [name for name, body in exports if "ffjni::guarded" not in body]
        self.assertEqual([], unguarded, f"unguarded JNI exports: {unguarded}")

    def test_string_reads_clear_pending_jni_exceptions_and_release_acquired_chars(self):
        source = CPP.read_text(encoding="utf-8")
        start = source.index("std::string jstr(")
        end = source.index("\n}\n", start) + 2
        body = source[start:end]
        self.assertIn("GetStringUTFChars", body)
        self.assertLess(body.index("GetStringUTFChars"), body.index("ExceptionCheck"))
        self.assertIn("env->ExceptionClear()", body)
        self.assertIn("ReleaseStringUTFChars(value, chars)", body)
        self.assertIn("return std::string(c)", body)

    def test_every_array_region_read_clears_a_pending_jni_exception(self):
        source = CPP.read_text(encoding="utf-8")
        reads = list(re.finditer(r"env->Get\w+ArrayRegion\s*\(", source))
        self.assertGreaterEqual(len(reads), 20)
        missing = []
        for read in reads:
            line = source.count("\n", 0, read.start()) + 1
            after = source[read.end() : read.end() + 260]
            if not re.search(r"checkArrayRead\s*\(", after):
                missing.append(line)
        self.assertEqual([], missing, f"array reads without immediate exception check at lines {missing}")


if __name__ == "__main__":
    unittest.main()
