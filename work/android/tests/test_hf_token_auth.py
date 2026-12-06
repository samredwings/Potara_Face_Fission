from pathlib import Path
import unittest

ROOT = Path(__file__).parents[1]
JAVA = ROOT / "app/src/main/java/com/facefusion/mobile"


class HuggingFaceTokenAuthTests(unittest.TestCase):
    def test_token_store_uses_android_keystore_and_authenticated_encryption(self):
        source = (JAVA / "HfTokenStore.kt").read_text(encoding="utf-8")
        self.assertIn('private const val KEYSTORE = "AndroidKeyStore"', source)
        self.assertIn('KeyStore.getInstance(KEYSTORE)', source)
        self.assertIn('Cipher.getInstance("AES/GCM/NoPadding")', source)
        self.assertIn('GCMParameterSpec(128', source)
        self.assertNotIn('putString("token", token)', source)

    def test_bfs_attaches_optional_bearer_token_to_all_hugging_face_requests(self):
        source = (JAVA / "BfsHosted.kt").read_text(encoding="utf-8")
        self.assertIn('setRequestProperty("Authorization", "Bearer $it")', source)
        self.assertIn("hfToken: String?", source)
        self.assertIn("openHubRevision(token)", source)
        self.assertIn("open(\"/gradio_api/upload\", \"POST\", token)", source)
        self.assertIn("open(\"/gradio_api/call/face_swap\", \"POST\", token)", source)
        self.assertIn("authentication required: check the saved HF token", source)
        self.assertIn("does not have access to this Space", source)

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
