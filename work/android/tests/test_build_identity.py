from pathlib import Path
import re
import unittest

ANDROID = Path(__file__).resolve().parents[1]


class BuildIdentityTests(unittest.TestCase):
    def test_dev_identity_is_explicit_and_stable_identity_is_default(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        self.assertIn('gradleProperty("devBuild")', gradle)
        self.assertIn('?: false', gradle)
        self.assertIn('applicationId = "com.potara.facefission$idSuffix"', gradle)
        self.assertIn('buildConfigField("boolean", "DEV_BUILD", devBuild.toString())', gradle)
        self.assertNotIn('hasCompatibilityApi', gradle)
        self.assertNotIn('val hasCompatibilityApi = file(', gradle)

    def test_manual_cpu_workflow_defaults_to_isolated_parallel_install(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-cpu-apk.yml").read_text()
        self.assertIn("workflow_dispatch:", workflow)
        self.assertIn("parallel_install:", workflow)
        self.assertIn("default: true", workflow)
        self.assertIn('GRADLE_FLAGS+=("-PdevBuild=true")', workflow)
        self.assertIn("PARALLEL_INSTALL: ${{ github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.parallel_install) }}", workflow)

    def test_parallel_install_apk_identity_is_verified_before_upload(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-cpu-apk.yml").read_text()
        self.assertIn("EXPECTED_APP_ID=com.potara.facefission.dev.debug", workflow)
        self.assertIn('grep -F "package: name=\'$EXPECTED_APP_ID\'"', workflow)
        self.assertIn("APPLICATION_ID=$EXPECTED_APP_ID", workflow)
        self.assertIn("potara-face-fission-ncnn-cpu-arm64-parallel-device-debug", workflow)
        self.assertIn("Upload verified APK", workflow)

    def test_diagnostic_update_uses_a_new_installable_test_build_identity(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        version_code = re.search(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$", gradle)
        version_name = re.search(r'(?m)^\s*versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)\$variantTag"', gradle)
        self.assertIsNotNone(version_code)
        self.assertGreater(int(version_code.group(1)), 0)
        self.assertIsNotNone(version_name)

    def test_push_cpu_workflow_builds_isolated_identity_automatically(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-cpu-apk.yml").read_text()
        push_condition = "github.event_name == 'push'"
        isolated_artifact = "potara-face-fission-ncnn-cpu-arm64-parallel-device-debug"
        self.assertIn(push_condition, workflow)
        self.assertIn("EXPECTED_APP_ID=com.potara.facefission.dev.debug", workflow)
        self.assertIn(isolated_artifact, workflow)
        self.assertIn("PARALLEL_INSTALL: ${{ github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.parallel_install) }}", workflow)

    def test_vulkan_workflow_uses_the_parallel_install_identity(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-vulkan-apk.yml").read_text()
        self.assertIn("-PdevBuild=true", workflow)
        self.assertIn("APPLICATION_ID=com.potara.facefission.dev.debug", workflow)
        self.assertIn("package: name='com.potara.facefission.dev.debug'", workflow)
        self.assertNotIn("26e42fd0b5a7a615289a50c34ca5af2b26ca8a2ec1eba4e9919e755b77da7eb2", workflow)

    def test_cpu_workflow_is_cpu_only_and_offline_mode_is_explicit(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-cpu-apk.yml").read_text()
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        main = (ANDROID / "app/src/main/java/com/potara/facefission/MainActivity.kt").read_text()
        bfs = (ANDROID / "app/src/main/java/com/potara/facefission/BfsHosted.kt").read_text()
        self.assertNotIn("-PofflineOnly=true", workflow)
        self.assertIn('buildConfigField("boolean", "OFFLINE_ONLY"', gradle)
        self.assertIn('buildConfigField("boolean", "CPU_ONLY"', gradle)
        self.assertIn('} ?: false', gradle)
        self.assertIn('offlineOnly = BuildConfig.OFFLINE_ONLY', main)
        self.assertIn('if (BuildConfig.OFFLINE_ONLY)', main)
        self.assertIn("Hosted BFS is disabled in the offline-only build", bfs)

    def test_signed_release_verifies_the_new_stable_package_id(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/signed-cpu-release.yml").read_text()
        self.assertIn("package: name='com.potara.facefission'", workflow)
        self.assertIn("check_version_bump.py --base-ref HEAD^", workflow)

    def test_maven_central_mirror_fallback_is_configured_for_ci_rate_limits(self):
        settings = (ANDROID / "settings.gradle.kts").read_text()
        self.assertIn("maven-central.storage-download.googleapis.com/maven2", settings)


if __name__ == "__main__":
    unittest.main()
