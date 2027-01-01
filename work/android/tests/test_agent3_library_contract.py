"""Static contract tests for the Agent 3 Library and launcher integration."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
MAIN = ROOT / "work/android/app/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class Agent3LibraryContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = ET.parse(MAIN / "AndroidManifest.xml").getroot()
        cls.library = (MAIN / "java/com/potara/facefission/ui/LibraryScreen.kt").read_text()
        cls.icons = (MAIN / "java/com/potara/facefission/ui/LauncherIconManager.kt").read_text()
        cls.settings = (MAIN / "java/com/potara/facefission/ui/SettingsScreen.kt").read_text()
        cls.scaffold = (MAIN / "java/com/potara/facefission/ui/AppScaffold.kt").read_text()

    def test_main_activity_is_not_a_second_launcher_entry(self):
        activity = next(x for x in self.manifest.findall("application/activity")
                        if x.get(ANDROID + "name") == ".MainActivity")
        self.assertFalse(any(
            f.get(ANDROID + "name") == "android.intent.action.MAIN"
            for intent in activity.findall("intent-filter")
            for f in intent.findall("action")
        ))

    def test_exactly_one_launcher_alias_is_enabled_by_default(self):
        aliases = {
            x.get(ANDROID + "name"): x
            for x in self.manifest.findall("application/activity-alias")
            if any(
                f.get(ANDROID + "name") == "android.intent.action.MAIN"
                for intent in x.findall("intent-filter")
                for f in intent.findall("action")
            )
        }
        self.assertEqual(set(aliases), {".MainActivityAliasDefault", ".MainActivityAliasEmerald"})
        self.assertEqual(aliases[".MainActivityAliasDefault"].get(ANDROID + "enabled"), "false")
        self.assertEqual(aliases[".MainActivityAliasEmerald"].get(ANDROID + "enabled"), "true")
        self.assertTrue((MAIN / "res/mipmap-nodpi/ic_launcher_emerald.png").is_file())
        self.assertEqual(aliases[".MainActivityAliasEmerald"].get(ANDROID + "icon"), "@mipmap/ic_launcher")

    def test_launcher_manager_targets_only_declared_aliases(self):
        for alias in ("MainActivityAliasDefault", "MainActivityAliasEmerald"):
            self.assertIn(alias, self.icons)
        self.assertIn("COMPONENT_ENABLED_STATE_ENABLED", self.icons)
        self.assertIn("COMPONENT_ENABLED_STATE_DISABLED", self.icons)
        self.assertLess(
            self.icons.index("COMPONENT_ENABLED_STATE_ENABLED"),
            self.icons.index("COMPONENT_ENABLED_STATE_DISABLED"),
        )
        self.assertNotIn("com.facefusion.mobile", self.icons)
        self.assertIn('ComponentName(context.packageName, "$COMPONENT_NAMESPACE.$alias")', self.icons)
        self.assertIn('COMPONENT_NAMESPACE = "com.potara.facefission"', self.icons)
        self.assertNotIn('ComponentName(context, "${context.packageName}.', self.icons)

    def test_library_reads_app_media_and_both_job_stores(self):
        for required in (
            "MediaStore", "Pictures/Potara Face Fission/%", "Movies/Potara Face Fission/%",
            "savedFaces", "VideoJobStore", "BatchJobStore", "onPauseJob", "onResumeJob",
            "onCancelJob", "onPauseBatch", "onResumeBatch", "onCancelBatch",
            "shareUri", "contentResolver.delete",
        ):
            with self.subTest(required=required):
                self.assertIn(required, self.library)

    def test_library_is_reachable_from_primary_navigation(self):
        self.assertIn("Screen.Library", self.scaffold)
        self.assertIn("Library", self.scaffold)

    def test_about_keeps_attribution_and_removes_promotional_links(self):
        self.assertIn("set_about_author", self.settings)
        self.assertIn("set_link_project", self.settings)
        self.assertIn("set_link_upstream", self.settings)
        self.assertIn("set_link_licence", self.settings)
        self.assertNotIn("buymeacoffee.com", self.settings)
        self.assertNotIn("nightmare-mobile", self.settings)
        self.assertNotIn("npuforge", self.settings)


if __name__ == "__main__":
    unittest.main()
