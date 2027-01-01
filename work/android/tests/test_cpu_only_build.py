from pathlib import Path
import unittest

ANDROID = Path(__file__).resolve().parents[1]
CPP = ANDROID / "app/src/main/cpp"
JAVA = ANDROID / "app/src/main/java/com/potara/facefission"


class CpuOnlyBuildTests(unittest.TestCase):
    def test_gradle_cpu_only_mode_skips_qnn_and_requires_cpu_ncnn(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        self.assertIn('gradleProperty("cpuOnly")', gradle)
        self.assertIn('onlyIf { !qnnDisabledBuild }', gradle)
        self.assertIn('NCNN_VULKAN:BOOL=OFF', gradle)
        self.assertIn('NCNN_OPENMP:BOOL=ON', gradle)
        self.assertIn('"-DFF_QNN=" + if (qnnDisabledBuild) "OFF" else "ON"', gradle)
        self.assertIn('"-DFF_NCNN=" + if (hasNcnn) "ON" else "OFF"', gradle)

    def test_cmake_cpu_only_build_uses_compatibility_stubs(self):
        cmake = (CPP / "CMakeLists.txt").read_text()
        self.assertIn('option(FF_QNN "Build the Qualcomm QAIRT/QNN backend" ON)', cmake)
        self.assertIn('option(FF_NCNN_VULKAN "Enable ncnn Vulkan support in the staged library" OFF)', cmake)
        self.assertIn('list(APPEND FFNATIVE_SOURCES ffqnn_stub.cpp ffnn_qnn_stub.cpp)', cmake)
        self.assertIn('target_sources(ffnative PRIVATE ffnn_ncnn.cpp)', cmake)
        self.assertIn('At least one inference backend must be enabled', cmake)

    def test_ci_has_a_pinned_arm64_native_compile_job_with_backend_stubs(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/android-ci.yml").read_text()
        cmake = (CPP / "CMakeLists.txt").read_text()
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        self.assertIn("'cmake;3.22.1'", workflow)
        self.assertIn("'ndk;27.2.12479018'", workflow)
        self.assertIn("Native C++ compile (ARM64, backend stubs)", workflow)
        self.assertIn("-DFF_QNN=OFF", workflow)
        self.assertIn("-DFF_NCNN=OFF", workflow)
        self.assertIn("-DFF_COMPILE_ONLY=ON", workflow)
        self.assertIn('"$CMAKE" --build', workflow)
        self.assertIn('option(FF_COMPILE_ONLY "Compile native JNI/pipeline with backend stubs (CI)" OFF)', cmake)
        self.assertIn("if(NOT FF_QNN AND NOT FF_NCNN AND NOT FF_COMPILE_ONLY)", cmake)
        self.assertIn("abortOnError = true", gradle)

    def test_compile_only_mode_keeps_jni_and_pipeline_sources_with_qnn_stubs(self):
        cmake = (CPP / "CMakeLists.txt").read_text()
        self.assertIn("ffjni.cpp ffpipe.cpp ffcv.cpp ffnn.cpp ffaudio.cpp ffportrait.cpp", cmake)
        self.assertIn("list(APPEND FFNATIVE_SOURCES ffqnn_stub.cpp ffnn_qnn_stub.cpp)", cmake)
        self.assertIn("if(FF_NCNN)", cmake)
        self.assertIn("target_sources(ffnative PRIVATE ffnn_ncnn.cpp)", cmake)
        self.assertIn("FF_COMPILE_ONLY is only for backend-stub CI builds", cmake)

    def test_cpu_only_qnn_stubs_do_not_include_proprietary_sdk_headers(self):
        for name in ("ffqnn_stub.cpp", "ffnn_qnn_stub.cpp"):
            source = (CPP / name).read_text()
            self.assertNotIn('#include "QNN/', source)
            self.assertIn('CPU-only build', source)

    def test_qnn_stub_does_not_advertise_a_fake_arch_tier(self):
        source = (CPP / "ffqnn_stub.cpp").read_text()
        self.assertIn('tierChain(const DeviceInfo&) { return {}; }', source)
        self.assertIn('pickTier(const DeviceInfo&) { return {}; }', source)

    def test_gpu_controls_are_only_exposed_when_vulkan_is_compiled(self):
        native = (CPP / "ffjni.cpp").read_text()
        pipe = (JAVA / "NativePipe.kt").read_text()
        activity = (JAVA / "MainActivity.kt").read_text()
        self.assertIn('FFNN_NCNN_HAVE_VULKAN', native)
        self.assertIn('hasNcnnVulkanBackend(): Boolean', pipe)
        self.assertIn('if (NativePipe.hasNcnnVulkanBackend()) ::onNcnnGpu', activity)

    def test_host_smoke_harness_checks_required_graphs_and_finite_outputs(self):
        source = (ANDROID / "tests/ncnn_cpu_smoke.cpp").read_text()
        script = (ANDROID / "tests/run_ncnn_cpu_smoke.sh").read_text()
        for model in ("yoloface", "fan2d", "arcface", "hyperswap"):
            self.assertIn('"' + model + '"', source)
        self.assertIn('std::isfinite(value)', source)
        self.assertIn('NCNN_VULKAN=OFF', script)
        self.assertIn('MODEL_DIR', script)

    def test_host_smoke_uses_ncnn_aligned_input_mats_for_external_cpu_tensors(self):
        source = (ANDROID / "tests/ncnn_cpu_smoke.cpp").read_text()
        self.assertIn('#include "net.h"', source)
        self.assertIn("std::vector<ncnn::Mat> storage", source)
        self.assertIn("buffer.create(shape[2], shape[1], shape[0], sizeof(float), 1)", source)
        self.assertIn("storage.back().data", source)
        self.assertNotIn("std::vector<std::vector<float>> storage", source)

    def test_published_cpu_core_models_match_the_native_and_kotlin_maps(self):
        native = (CPP / "ffnn_ncnn.cpp").read_text()
        paths = (JAVA / "ModelPaths.kt").read_text()
        for model in ("yoloface", "fan2d", "arcface", "hyperswap"):
            self.assertIn('{"' + model + '"', native)
            self.assertIn('"' + model + '" to', paths)

    def test_settings_never_describe_a_cpu_only_ncnn_build_as_gpu_accelerated(self):
        activity = (JAVA / "MainActivity.kt").read_text()
        settings = (JAVA / "ui/SettingsScreen.kt").read_text()
        strings = (ANDROID / "app/src/main/res/values/strings.xml").read_text()
        self.assertIn('deviceUi.gpu) R.string.set_models_gpu else R.string.set_models_cpu', activity)
        self.assertIn('device.gpu) R.string.set_ncnn_note else R.string.set_ncnn_note_cpu', settings)
        self.assertIn('R.string.set_runtime_pinned_note', settings)
        self.assertIn('name="set_models_cpu"', strings)
        self.assertIn('name="set_ncnn_note_cpu"', strings)

    def test_unconverted_optional_processors_are_not_advertised_as_ncnn_models(self):
        paths = (JAVA / "ModelPaths.kt").read_text()
        screen = (JAVA / "ui/SwapScreen.kt").read_text()
        for unsupported in ('"edtalk" to', '"fan685" to', '"liveportrait" to'):
            self.assertNotIn(unsupported, paths)
        self.assertIn('installed = hasLipSyncer', screen)
        self.assertIn('installed = hasFaceEditor', screen)
        activity = (JAVA / "MainActivity.kt").read_text()
        self.assertIn('if (ModelPaths.filesFor(tier, model).isEmpty())', activity)
        self.assertIn('R.string.processor_unavailable_runtime', activity)


    def test_ncnn_only_vulkan_mode_skips_qnn_and_builds_a_real_vulkan_backend(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        workflow_path = ANDROID.parents[1] / ".github/workflows/ncnn-vulkan-apk.yml"
        self.assertTrue(workflow_path.is_file(), "the Vulkan APK workflow must exist")
        workflow = workflow_path.read_text()
        native = (CPP / "ffnn_ncnn.cpp").read_text()

        self.assertIn('ncnn, Vulkan checked against the CPU', native)
        self.assertIn('ffnn: GPU check FAILED', native)
        self.assertIn('verifyGpu()', native)
        self.assertIn('gradleProperty("ncnnOnly")', gradle)
        self.assertIn("val qnnDisabledBuild = cpuOnlyBuild || ncnnOnlyBuild", gradle)
        self.assertIn("onlyIf { !qnnDisabledBuild }", gradle)
        self.assertIn('"-DFF_QNN=" + if (qnnDisabledBuild) "OFF" else "ON"', gradle)
        self.assertIn('if (qnnDisabledBuild) excludes += "libQnn*.so"', gradle)
        self.assertIn('if (hasNcnn && ncnnVulkanEnabled && !cpuOnlyBuild) "ON" else "OFF"', gradle)

        self.assertIn("NCNN_VULKAN=ON", workflow)
        self.assertIn("NCNN_OPENMP=ON", workflow)
        self.assertIn("ANDROID_PLATFORM=android-24", workflow)
        self.assertIn("submodule update --init", workflow)
        self.assertIn("-PncnnOnly=true", workflow)
        self.assertIn("-PdevBuild=true", workflow)
        self.assertIn("APPLICATION_ID=com.potara.facefission.dev.debug", workflow)
        self.assertIn("potara-face-fission-ncnn-vulkan-arm64-parallel-device-debug", workflow)
        self.assertIn("FF_NCNN_VULKAN:BOOL=ON", workflow)
        self.assertIn("FFNN_NCNN_HAVE_VULKAN", workflow)



if __name__ == "__main__":
    unittest.main()
