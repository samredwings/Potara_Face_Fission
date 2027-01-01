from pathlib import Path
import sys
import unittest

TEST_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TEST_DIR))

from check_version_bump import parse_identity, validate_bump


class VersionBumpTests(unittest.TestCase):
    def test_parses_gradle_identity(self):
        gradle = '''
        versionCode = 138
        versionName = "0.9.60$variantTag"
        '''
        self.assertEqual(parse_identity(gradle), ((0, 9, 60), 138))

    def test_patch_bump_for_small_fix(self):
        validate_bump((0, 9, 60), 138, (0, 9, 61), 139)

    def test_minor_bump_resets_patch_for_medium_fix(self):
        validate_bump((0, 9, 60), 138, (0, 10, 0), 139)

    def test_major_bump_resets_minor_and_patch(self):
        validate_bump((0, 9, 60), 138, (1, 0, 0), 139)

    def test_rejects_reused_semver(self):
        with self.assertRaises(ValueError):
            validate_bump((0, 9, 60), 138, (0, 9, 60), 139)

    def test_rejects_minor_bump_without_patch_reset(self):
        with self.assertRaises(ValueError):
            validate_bump((0, 9, 60), 138, (0, 10, 60), 139)

    def test_rejects_version_code_reuse_or_skips(self):
        with self.assertRaises(ValueError):
            validate_bump((0, 9, 60), 138, (0, 10, 0), 138)
        with self.assertRaises(ValueError):
            validate_bump((0, 9, 60), 138, (0, 10, 0), 140)


if __name__ == "__main__":
    unittest.main()
