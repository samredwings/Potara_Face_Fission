import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = "{http://schemas.android.com/apk/res/android}"


class ApiServiceManifestTest(unittest.TestCase):
    def test_user_enabled_api_listener_uses_special_use_not_six_hour_data_sync(self):
        manifest = ET.parse(Path(__file__).parents[1] / "app/src/main/AndroidManifest.xml").getroot()
        permissions = {node.attrib.get(ANDROID + "name") for node in manifest.findall("uses-permission")}
        self.assertIn("android.permission.FOREGROUND_SERVICE_SPECIAL_USE", permissions)

        app = manifest.find("application")
        service = next(node for node in app.findall("service")
                       if node.attrib.get(ANDROID + "name") == ".ApiService")
        self.assertEqual("specialUse", service.attrib.get(ANDROID + "foregroundServiceType"))
        properties = {node.attrib.get(ANDROID + "name"): node.attrib.get(ANDROID + "value")
                      for node in service.findall("property")}
        subtype = properties.get("android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE", "")
        self.assertIn("local network API server", subtype)
        self.assertIn("connected computer", subtype)


if __name__ == "__main__":
    unittest.main()
