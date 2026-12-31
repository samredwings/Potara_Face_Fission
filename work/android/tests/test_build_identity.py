from pathlib import Path
import re
import unittest

ANDROID = Path(__file__).resolve().parents[1]


class BuildIdentityTests(unittest.TestCase):
    def test_dev_identity_is_explicit_and_stable_identity_is_default(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        self.assertIn('gradleProperty("devBuild")', gradle)
        self.assertIn('?: false', gradle)
        self.assertIn('applicationId = "com.facefusion.mobile$idSuffix"', gradle)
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
        self.assertIn("EXPECTED_APP_ID=com.facefusion.mobile.dev.debug", workflow)
        self.assertIn('grep -F "package: name=\'$EXPECTED_APP_ID\'"', workflow)
        self.assertIn("APPLICATION_ID=$EXPECTED_APP_ID", workflow)
        self.assertIn("potara-face-fission-ncnn-cpu-arm64-parallel-device-debug", workflow)
        self.assertIn("Upload verified APK", workflow)

    def test_diagnostic_update_uses_a_new_installable_test_build_identity(self):
        gradle = (ANDROID / "app/build.gradle.kts").read_text()
        version_code = re.search(r"(?m)^\\s*versionCode\\s*=\\s*(\\d+)\\s*$", gradle)
        version_name = re.search(r'(?m)^\\s*versionName\\s*=\\s*"([0-9]+\\.[0-9]+\\.[0-9]+)\\$variantTag"', gradle)
        self.assertIsNotNone(version_code)
        self.assertGreater(int(version_code.group(1)), 0)
        self.assertIsNotNone(version_name)

    def test_push_cpu_workflow_builds_isolated_identity_automatically(self):
        workflow = (ANDROID.parents[1] / ".github/workflows/ncnn-cpu-apk.yml").read_text()
        push_condition = "github.event_name == 'push'"
        isolated_artifact = "potara-face-fission-ncnn-cpu-arm64-parallel-device-debug"
        self.assertIn(push_condition, workflow)
        self.assertIn("EXPECTED_APP_ID=com.facefusion.mobile.dev.debug", workflow)
        self.assertIn(isolated_artifact, workflow)
        self.assertIn("PARALLEL_INSTALL: ${{ github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.parallel_install) }}", workflow)


if __name__ == "__main__":
    unittest.main()
