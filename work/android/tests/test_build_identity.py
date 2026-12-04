from pathlib import Path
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


if __name__ == "__main__":
    unittest.main()
