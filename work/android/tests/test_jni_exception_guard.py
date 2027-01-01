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

    def test_all_f04_entrypoints_validate_input_array_lengths_before_copying(self):
        source = CPP.read_text(encoding="utf-8")
        exports = dict(jni_export_bodies(source))
        expected = {
            "Java_com_potara_facefission_NativePipe_setSource": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "ffcv::Image img"),
            ],
            "Java_com_potara_facefission_NativePipe_addSource": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "ffcv::Image img"),
            ],
            "Java_com_potara_facefission_NativePipe_setPortrait": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "ffcv::Image img"),
            ],
            "Java_com_potara_facefission_NativePipe_portraitFrame": [
                ("checkBgrArray(env, jFrame", "GetByteArrayRegion(jFrame", "ffcv::Image img"),
                ("checkBgrArray(env, jDriver", "GetByteArrayRegion(jDriver", "ffcv::Image d"),
            ],
            "Java_com_potara_facefission_NativePipe_processFrame": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "ffcv::Image img"),
            ],
            "Java_com_potara_facefission_NativePipe_processFrameAt": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "ffcv::Image img"),
            ],
            "Java_com_potara_facefission_NativePipe_argbToBgr": [
                ("checkArrayLength(env, jArgb", "GetIntArrayRegion(jArgb", "std::vector<int32_t> px"),
            ],
            "Java_com_potara_facefission_NativePipe_bgrToArgb": [
                ("checkArrayLength(env, jBgr", "GetByteArrayRegion(jBgr", "std::vector<uint8_t> bgr"),
            ],
            "Java_com_potara_facefission_NativePipe_bgrToImagePlanes": [
                ("checkBgrArray(env, jBgr", "GetByteArrayRegion(jBgr", "std::vector<uint8_t> bgr"),
            ],
        }
        for name, checks in expected.items():
            with self.subTest(entrypoint=name):
                self.assertIn(name, exports)
                body = exports[name]
                for check, copy, allocation in checks:
                    self.assertIn(check, body)
                    self.assertIn(copy, body)
                    self.assertIn(allocation, body)
                    self.assertLess(body.index(check), body.index(copy), f"{name} copies before length validation")
                    self.assertLess(body.index(check), body.index(allocation), f"{name} allocates before length validation")
        helper_start = source.index("bool checkedArrayLength(")
        helper_end = source.index("\n}", helper_start) + 2
        helper = source[helper_start:helper_end]
        self.assertIn("env->GetArrayLength", helper)
        self.assertIn("env->ExceptionCheck()", helper)
        self.assertIn("env->ExceptionClear()", helper)
        length_check_start = source.index("bool checkArrayLength(")
        length_check = source[length_check_start:source.index("\n}", length_check_start) + 2]
        self.assertIn("std::numeric_limits<jsize>::max()", length_check)
        bgr_check_start = source.index("bool checkBgrArray(")
        bgr_check = source[bgr_check_start:source.index("\n}", bgr_check_start) + 2]
        self.assertIn("ffjni::checkedBgrByteCount", bgr_check)

    def test_checked_bgr_byte_count_rejects_invalid_and_unrepresentable_dimensions(self):
        compiler = shutil.which("c++") or shutil.which("g++") or shutil.which("clang++")
        self.assertIsNotNone(compiler, "a C++ compiler is required for the native buffer test")
        with tempfile.TemporaryDirectory(prefix="potara-jni-buffer-") as temp_dir:
            binary = Path(temp_dir) / "ffjni_buffer_test"
            subprocess.run(
                [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(GUARD_TEST), "-o", str(binary)],
                check=True,
                capture_output=True,
                text=True,
            )
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

    def test_argb_conversions_enforce_the_64m_pixel_cap_before_math_and_allocation(self):
        source = CPP.read_text(encoding="utf-8")
        exports = dict(jni_export_bodies(source))
        cases = {
            "Java_com_potara_facefission_NativePipe_argbToBgr": (
                "checkedFramePixelCount(w, h",
                ["GetIntArrayRegion(jArgb", "std::vector<int32_t> px"],
            ),
            "Java_com_potara_facefission_NativePipe_bgrToArgb": (
                "checkedFramePixelCount(w, h",
                ["GetByteArrayRegion(jBgr", "std::vector<uint8_t> bgr"],
            ),
        }
        for name, (dimension_check, dependent_work) in cases.items():
            with self.subTest(entrypoint=name):
                body = exports[name]
                check_at = body.index(dimension_check)
                for token in dependent_work:
                    self.assertGreater(body.index(token), check_at, f"{name}: {token} precedes the size check")
        output_body = exports["Java_com_potara_facefission_NativePipe_bgrToArgb"]
        self.assertLess(
            output_body.index("checkedFramePixelCount(dstW, dstH"),
            output_body.index("std::vector<int32_t> out"),
        )
        helper = (ROOT / "app/src/main/cpp/ffjni_buffer.h").read_text(encoding="utf-8")
        self.assertIn("int64_t", helper)
        self.assertIn("64ULL * 1024ULL * 1024ULL", helper)
        self.assertIn("width <= 0 || height <= 0", helper)

    def test_checked_frame_pixel_count_covers_boundary_and_large_overflow_inputs(self):
        compiler = shutil.which("c++") or shutil.which("g++") or shutil.which("clang++")
        self.assertIsNotNone(compiler, "a C++ compiler is required for the native pixel-limit test")
        with tempfile.TemporaryDirectory(prefix="potara-jni-pixels-") as temp_dir:
            binary = Path(temp_dir) / "ffjni_pixel_test"
            subprocess.run(
                [compiler, "-std=c++17", "-Wall", "-Wextra", "-Werror", str(GUARD_TEST), "-o", str(binary)],
                check=True,
                capture_output=True,
                text=True,
            )
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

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


    def test_raw_array_length_query_is_centralized(self):
        source = CPP.read_text(encoding="utf-8")
        self.assertEqual(1, source.count("env->GetArrayLength("))
        helper = source.split("bool checkedArrayLength(", 1)[1].split("\n}", 1)[0]
        self.assertIn("env->ExceptionCheck()", helper)
        self.assertIn("env->ExceptionClear()", helper)
        self.assertIn("*outLength = actual", helper)

    def test_raw_array_writes_exist_only_inside_checked_helpers(self):
        source = CPP.read_text(encoding="utf-8")
        writes = re.findall(r"env->Set\w+ArrayRegion\s*\(", source)
        self.assertEqual(3, len(writes))
        for name in ("writeByteArray", "writeFloatArray", "writeIntArray"):
            self.assertIn("bool " + name + "(", source)
            body = source.split("bool " + name + "(", 1)[1].split("\n}", 1)[0]
            self.assertIn("checkArrayWrite(env, operation)", body)

    def test_jni_write_exception_is_cleared_and_reported(self):
        source = CPP.read_text(encoding="utf-8")
        body = source.split("bool checkArrayWrite(", 1)[1].split("\n}", 1)[0]
        self.assertIn("env->ExceptionCheck()", body)
        self.assertIn("env->ExceptionClear()", body)
        self.assertIn("JNI array write failed", body)
        self.assertIn("ffjni::setErrorNoThrow", body)

    def test_lip_reference_count_is_bounded_before_multiplication_or_allocation(self):
        source = CPP.read_text(encoding="utf-8")
        body = source.split("Java_com_potara_facefission_NativePipe_setLipReferences", 1)[1]
        body = body.split("}, [&]() -> jboolean", 1)[0]
        bound = body.index("n > std::numeric_limits<jsize>::max() / 512")
        multiply = body.index("static_cast<size_t>(n) * 512")
        allocate = body.index("std::vector<float> flat(expectedFloats)")
        self.assertLess(bound, multiply)
        self.assertLess(multiply, allocate)
        self.assertIn("checkArrayLength(env, jFlat, expectedFloats", body)

    def test_optional_jni_arrays_use_checked_lengths_and_native_declarations_stay_aligned(self):
        source = CPP.read_text(encoding="utf-8")
        for name in ("jPadding", "jSliders", "jPcm", "jY", "jU", "jV",
                     "jOriginalBgrOut", "jFaceBoxesOut", "jBgrOut"):
            self.assertIn("checkedArrayLength(env, " + name, source)
        kotlin = (ROOT / "app/src/main/java/com/potara/facefission/NativePipe.kt").read_text(encoding="utf-8")
        native_exports = re.findall(
            r"JNIEXPORT\s+\w+\s+JNICALL\s+Java_com_potara_facefission_NativePipe_(\w+)\s*\(",
            source,
        )
        kotlin_exports = re.findall(r"\bexternal\s+fun\s+(\w+)\s*\(", kotlin)
        self.assertEqual(
            set(kotlin_exports),
            set(native_exports),
            "Kotlin declarations and JNI exports must have matching method names",
        )
        self.assertEqual(len(native_exports), len(set(native_exports)), "duplicate JNI exports")
        self.assertEqual(
            len(kotlin_exports),
            len(set(kotlin_exports)),
            "duplicate Kotlin external declarations",
        )



if __name__ == "__main__":
    unittest.main()
