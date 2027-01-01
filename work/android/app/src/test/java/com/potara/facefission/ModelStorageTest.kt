package com.potara.facefission

import android.net.Uri
import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelStorageTest {
    @Test fun exportParentIsConvertedFromTreeUriToDocumentUri() {
        val tree = Uri.parse(
            "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FPotara%20Models"
        )
        val expectedId = DocumentsContract.getTreeDocumentId(tree)

        val parent = ModelStorage.exportParentDocumentUri(tree)

        assertNotEquals(tree, parent)
        assertEquals(expectedId, DocumentsContract.getDocumentId(parent))
        assertEquals(expectedId, DocumentsContract.getTreeDocumentId(parent))
    }

    @Test(expected = IllegalArgumentException::class)
    fun exportParentRejectsNonTreeUris() {
        ModelStorage.exportParentDocumentUri(
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload")
        )
    }
}
