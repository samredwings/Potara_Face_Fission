package com.potara.facefission

import android.net.Uri
import android.provider.DocumentsContract

/** Android Storage Access Framework URI helpers for portable model backups. */
internal object ModelStorage {
    /**
     * OpenDocumentTree returns a tree URI. createDocument() requires the selected folder's
     * document URI, so resolve the tree's document ID and rebuild the proper URI first.
     */
    fun exportParentDocumentUri(treeUri: Uri): Uri {
        require(treeUri.scheme == "content" && !treeUri.authority.isNullOrBlank()) {
            "The selected storage folder is not a content-provider URI"
        }
        val documentId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (e: Exception) {
            throw IllegalArgumentException("The selected URI is not a Storage Access Framework tree", e)
        }
        require(documentId.isNotBlank()) { "The selected storage folder has no document ID" }
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
    }
}
