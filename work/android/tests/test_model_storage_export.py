"""Regression checks for exporting private model files through Android's SAF tree URI."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java/com/potara/facefission/MainActivity.kt"
STORAGE = ROOT / "app/src/main/java/com/potara/facefission/ModelStorage.kt"


class ModelStorageExportTests(unittest.TestCase):
    def test_export_converts_the_selected_tree_uri_to_a_parent_document_uri(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun exportModelFiles(treeUri: Uri)", 1)[1].split(
            "private fun displayName(uri: Uri)", 1
        )[0]
        self.assertIn("ModelStorage.exportParentDocumentUri(treeUri)", body)
        self.assertIn("contentResolver, parentUri,", body)
        self.assertNotIn("createDocument(contentResolver, treeUri", body)

    def test_failed_partial_destination_is_deleted_so_export_can_be_retried(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun exportModelFiles(treeUri: Uri)", 1)[1].split(
            "private fun displayName(uri: Uri)", 1
        )[0]
        self.assertIn("var destination: Uri? = null", body)
        self.assertIn("DocumentsContract.deleteDocument(contentResolver, partial)", body)

    def test_export_reports_bytes_and_first_failure_instead_of_only_an_all_failed_count(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun exportModelFiles(treeUri: Uri)", 1)[1].split(
            "private fun displayName(uri: Uri)", 1
        )[0]
        self.assertIn("bytesCopied", body)
        self.assertIn("firstFailure", body)
        self.assertIn("file.length()", body)
