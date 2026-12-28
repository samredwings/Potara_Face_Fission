from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app/src/main"
JAVA = APP / "java/com/facefusion/mobile"


class PotaraBrandingTests(unittest.TestCase):
    def test_launcher_labels_use_potara_name_for_stable_and_dev_builds(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('"Potara Face Fission Dev" else "Potara Face Fission"', gradle)
        self.assertRegex(gradle, r'(?m)^\s*versionCode\s*=\s*[1-9]\d*\s*
        self.assertRegex(gradle, r'(?m)^\s*versionName\s*=\s*\"[^\"]+\$variantTag\"')
        self.assertIn('archivesBaseName", "potara-face-fission-$versionName', gradle)

    def test_in_app_wordmark_displays_full_potara_name(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn('append("POTARA ")', components)
        self.assertIn('append("FACE FISSION")', components)

    def test_gallery_destinations_use_potara_folder(self):
        saver = (JAVA / "GallerySaver.kt").read_text(encoding="utf-8")
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn('DIRECTORY_MOVIES + "/Potara Face Fission"', saver)
        self.assertIn('DIRECTORY_PICTURES + "/Potara Face Fission"', saver)
        self.assertIn("Movies/Potara Face Fission", strings)
        self.assertIn("Pictures/Potara Face Fission", strings)
        main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn('"Movies/Potara Face Fission/"', main)
        self.assertIn('"Pictures/Potara Face Fission/"', main)
        self.assertIn('"potara-face-fission_%d.png"', main)

    def test_notifications_and_bug_reports_use_potara_name(self):
        api = (JAVA / "ApiService.kt").read_text(encoding="utf-8")
        report = (JAVA / "BugReport.kt").read_text(encoding="utf-8")
        self.assertIn('setContentTitle("Potara Face Fission API is running")', api)
        self.assertIn('Potara Face Fission bug report', report)
        webui = (APP / "assets/webui.html").read_text(encoding="utf-8")
        self.assertIn('<title>Potara Face Fission</title>', webui)

    def test_in_app_mark_uses_the_supplied_emerald_launcher_png(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn("painterResource(R.mipmap.ic_launcher_emerald)", components)
        self.assertNotIn("painterResource(R.drawable.ff_mark)", components)
        self.assertTrue((APP / "res/mipmap-nodpi/ic_launcher_emerald.png").is_file())

    def test_launcher_icon_and_brand_mark_are_present(self):
        res = APP / "res"
        for resource in ("drawable/ic_potara_mark.xml", "drawable/ff_mark.xml", "drawable/ic_launcher_plate.xml", "mipmap-anydpi-v26/ic_launcher.xml", "mipmap-anydpi-v26/ic_launcher_round.xml"):
            self.assertTrue((res / resource).is_file())
        manifest = (APP / "AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:icon="@mipmap/ic_launcher"', manifest)
        self.assertIn('android:roundIcon="@mipmap/ic_launcher_round"', manifest)
        adaptive = (res / "mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        self.assertIn('android:drawable="@mipmap/ic_launcher_emerald"', adaptive)

    def test_upstream_facefusion_attribution_remains_explicit(self):
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn("Potara Face Fission is an offline port of FaceFusion", strings)
        self.assertIn("FaceFusion (original) on GitHub", strings)


if __name__ == "__main__":
    unittest.main()
)
        self.assertRegex(gradle, r'(?m)^\s*versionCode\s*=\s*136\s*
        self.assertRegex(gradle, r'(?m)^\s*versionName\s*=\s*\"[^\"]+\$variantTag\"')
        self.assertIn('archivesBaseName", "potara-face-fission-$versionName', gradle)

    def test_in_app_wordmark_displays_full_potara_name(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn('append("POTARA ")', components)
        self.assertIn('append("FACE FISSION")', components)

    def test_gallery_destinations_use_potara_folder(self):
        saver = (JAVA / "GallerySaver.kt").read_text(encoding="utf-8")
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn('DIRECTORY_MOVIES + "/Potara Face Fission"', saver)
        self.assertIn('DIRECTORY_PICTURES + "/Potara Face Fission"', saver)
        self.assertIn("Movies/Potara Face Fission", strings)
        self.assertIn("Pictures/Potara Face Fission", strings)
        main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn('"Movies/Potara Face Fission/"', main)
        self.assertIn('"Pictures/Potara Face Fission/"', main)
        self.assertIn('"potara-face-fission_%d.png"', main)

    def test_notifications_and_bug_reports_use_potara_name(self):
        api = (JAVA / "ApiService.kt").read_text(encoding="utf-8")
        report = (JAVA / "BugReport.kt").read_text(encoding="utf-8")
        self.assertIn('setContentTitle("Potara Face Fission API is running")', api)
        self.assertIn('Potara Face Fission bug report', report)
        webui = (APP / "assets/webui.html").read_text(encoding="utf-8")
        self.assertIn('<title>Potara Face Fission</title>', webui)

    def test_in_app_mark_uses_the_supplied_emerald_launcher_png(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn("painterResource(R.mipmap.ic_launcher_emerald)", components)
        self.assertNotIn("painterResource(R.drawable.ff_mark)", components)
        self.assertTrue((APP / "res/mipmap-nodpi/ic_launcher_emerald.png").is_file())

    def test_launcher_icon_and_brand_mark_are_present(self):
        res = APP / "res"
        for resource in ("drawable/ic_potara_mark.xml", "drawable/ff_mark.xml", "drawable/ic_launcher_plate.xml", "mipmap-anydpi-v26/ic_launcher.xml", "mipmap-anydpi-v26/ic_launcher_round.xml"):
            self.assertTrue((res / resource).is_file())
        manifest = (APP / "AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:icon="@mipmap/ic_launcher"', manifest)
        self.assertIn('android:roundIcon="@mipmap/ic_launcher_round"', manifest)
        adaptive = (res / "mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        self.assertIn('android:drawable="@mipmap/ic_launcher_emerald"', adaptive)

    def test_upstream_facefusion_attribution_remains_explicit(self):
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn("Potara Face Fission is an offline port of FaceFusion", strings)
        self.assertIn("FaceFusion (original) on GitHub", strings)


if __name__ == "__main__":
    unittest.main()
)
        self.assertIn('versionName = "0.9.58$variantTag"', gradle)
        self.assertRegex(gradle, r'(?m)^\s*versionName\s*=\s*\"[^\"]+\$variantTag\"')
        self.assertIn('archivesBaseName", "potara-face-fission-$versionName', gradle)

    def test_in_app_wordmark_displays_full_potara_name(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn('append("POTARA ")', components)
        self.assertIn('append("FACE FISSION")', components)

    def test_gallery_destinations_use_potara_folder(self):
        saver = (JAVA / "GallerySaver.kt").read_text(encoding="utf-8")
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn('DIRECTORY_MOVIES + "/Potara Face Fission"', saver)
        self.assertIn('DIRECTORY_PICTURES + "/Potara Face Fission"', saver)
        self.assertIn("Movies/Potara Face Fission", strings)
        self.assertIn("Pictures/Potara Face Fission", strings)
        main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn('"Movies/Potara Face Fission/"', main)
        self.assertIn('"Pictures/Potara Face Fission/"', main)
        self.assertIn('"potara-face-fission_%d.png"', main)

    def test_notifications_and_bug_reports_use_potara_name(self):
        api = (JAVA / "ApiService.kt").read_text(encoding="utf-8")
        report = (JAVA / "BugReport.kt").read_text(encoding="utf-8")
        self.assertIn('setContentTitle("Potara Face Fission API is running")', api)
        self.assertIn('Potara Face Fission bug report', report)
        webui = (APP / "assets/webui.html").read_text(encoding="utf-8")
        self.assertIn('<title>Potara Face Fission</title>', webui)

    def test_in_app_mark_uses_the_supplied_emerald_launcher_png(self):
        components = (JAVA / "ui/Components.kt").read_text(encoding="utf-8")
        self.assertIn("painterResource(R.mipmap.ic_launcher_emerald)", components)
        self.assertNotIn("painterResource(R.drawable.ff_mark)", components)
        self.assertTrue((APP / "res/mipmap-nodpi/ic_launcher_emerald.png").is_file())

    def test_launcher_icon_and_brand_mark_are_present(self):
        res = APP / "res"
        for resource in ("drawable/ic_potara_mark.xml", "drawable/ff_mark.xml", "drawable/ic_launcher_plate.xml", "mipmap-anydpi-v26/ic_launcher.xml", "mipmap-anydpi-v26/ic_launcher_round.xml"):
            self.assertTrue((res / resource).is_file())
        manifest = (APP / "AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:icon="@mipmap/ic_launcher"', manifest)
        self.assertIn('android:roundIcon="@mipmap/ic_launcher_round"', manifest)
        adaptive = (res / "mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        self.assertIn('android:drawable="@mipmap/ic_launcher_emerald"', adaptive)

    def test_upstream_facefusion_attribution_remains_explicit(self):
        strings = (APP / "res/values/strings.xml").read_text(encoding="utf-8")
        self.assertIn("Potara Face Fission is an offline port of FaceFusion", strings)
        self.assertIn("FaceFusion (original) on GitHub", strings)


if __name__ == "__main__":
    unittest.main()
