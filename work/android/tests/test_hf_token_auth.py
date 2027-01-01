from pathlib import Path
import unittest

ROOT = Path(__file__).parents[1]
JAVA = ROOT / "app/src/main/java/com/potara/facefission"


class HuggingFaceTokenAuthTests(unittest.TestCase):
    def test_token_store_uses_android_keystore_and_authenticated_encryption(self):
        source = (JAVA / "HfTokenStore.kt").read_text(encoding="utf-8")
        self.assertIn('private const val KEYSTORE = "AndroidKeyStore"', source)
        self.assertIn('KeyStore.getInstance(KEYSTORE)', source)
        self.assertIn('Cipher.getInstance("AES/GCM/NoPadding")', source)
        self.assertIn('GCMParameterSpec(128', source)
        self.assertNotIn('putString("token", token)', source)

    def test_optional_bearer_token_is_sent_only_to_hub_revision_metadata(self):
        source = (JAVA / "BfsHosted.kt").read_text(encoding="utf-8")
        self.assertIn("hfToken: String?", source)
        self.assertIn("openHubRevision(token)", source)
        policy = source.split("internal object BfsHostedAuthPolicy", 1)[1].split("object BfsHosted", 1)[0]
        self.assertIn('private const val HUB_HOST = "huggingface.co"', policy)
        self.assertIn('host.equals(HUB_HOST, ignoreCase = true)', policy)
        self.assertIn('"Bearer $it"', policy)
        hub = source.split("private fun openHubRevision", 1)[1].split("private fun open(path:", 1)[0]
        self.assertIn("BfsHostedAuthPolicy.authorizationHeader(url.host, token)", hub)
        result_download = source.split("val result = try {", 1)[1].split("require(resultConnection.responseCode", 1)[0]
        self.assertIn("BfsHostedAuthPolicy.authorizationHeader(resultConnection.url.host, token)", result_download)
        public_space = source.split("private fun open(path:", 1)[1].split("private fun HttpURLConnection.readResponse", 1)[0]
        self.assertNotIn("Authorization", public_space)
        self.assertIn('open(\"/gradio_api/upload\", \"POST\")', source)
        self.assertIn('open(\"/gradio_api/call/face_swap\", \"POST\")', source)
        self.assertIn("the saved token is only used for Hub metadata", source)

    def test_settings_can_save_and_remove_a_masked_hf_token(self):
        settings = (JAVA / "ui/SettingsScreen.kt").read_text(encoding="utf-8")
        main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("PasswordVisualTransformation", settings)
        self.assertIn("onSaveHfToken", settings)
        self.assertIn("onClearHfToken", settings)
        self.assertIn("HfTokenStore.save", main)
        self.assertIn("HfTokenStore.clear", main)
        self.assertIn("HfTokenStore.load", main)

    def test_hf_token_is_not_written_to_app_logs(self):
        main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn('appendLog("HF token:', main)
        self.assertNotIn('appendLog("Hugging Face token:', main)


if __name__ == "__main__":
    unittest.main()
