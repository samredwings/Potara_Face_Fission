from pathlib import Path
import unittest

ANDROID = Path(__file__).resolve().parents[1]
API = ANDROID / "app/src/main/java/com/facefusion/mobile/ApiServer.kt"
MANIFEST = ANDROID / "app/src/main/AndroidManifest.xml"
STRINGS = ANDROID / "app/src/main/res/values/strings.xml"

class ApiServerSafetyTests(unittest.TestCase):
    def test_lan_bind_is_explicit_and_upload_ceiling_is_bounded(self):
        source = API.read_text()
        self.assertIn('InetAddress.getByName("0.0.0.0")', source)
        self.assertIn('InetAddress.getByName("127.0.0.1")', source)
        self.assertIn('const val MAX_UPLOAD = 256L * 1024 * 1024', source)
        self.assertIn('no bearer-token', source)

    def test_manifest_network_comment_acknowledges_all_online_features(self):
        manifest = MANIFEST.read_text()
        self.assertIn('optional hosted BFS still-image processing', manifest)
        self.assertNotIn('nothing else here talks to the network', manifest)

    def test_activity_docs_do_not_claim_api_authentication_exists(self):
        activity = (ANDROID / "app/src/main/java/com/facefusion/mobile/MainActivity.kt").read_text()
        self.assertIn("no bearer token: loopback", activity)
        self.assertNotIn("required either way", activity)

    def test_manifest_does_not_claim_socket_token_authentication(self):
        manifest = (ANDROID / "app/src/main/AndroidManifest.xml").read_text()
        self.assertIn("ApiServer has no bearer authentication", manifest)
        self.assertIn("loopback by default", manifest)
        self.assertNotIn("The token is what", manifest)

    def test_lan_warning_discloses_unauthenticated_trusted_network_scope(self):
        strings = STRINGS.read_text()
        self.assertIn('no access token', strings)
        self.assertIn('trusted network', strings)

if __name__ == "__main__":
    unittest.main()
