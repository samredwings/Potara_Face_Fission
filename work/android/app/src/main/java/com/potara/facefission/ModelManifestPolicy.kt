package com.potara.facefission

import org.json.JSONObject

/**
 * Strict schema-v2 manifest selection. A tier name is not a backend identity:
 * QNN arch tiers and the single NCNN set are separate, non-interchangeable variants.
 * Every advertised variant is validated before selection.
 */
internal object ModelManifestPolicy {
    data class Selection(val tier: String, val entries: List<ModelDownload.Entry>)

    private const val SOURCE_REPOSITORY = "AbrahamPJ/facefusion-mobile-models"
    private const val SOURCE_REVISION = "bf745b3de393a947270a109c10d4d7dfaadbfe26"
    private const val SOURCE_MANIFEST_SHA256 = "58bb02590be77a7f1ba6776674bf9e7c3d2d4d2a90441d44fea9a22138d757d9"

    fun resolve(root: JSONObject, requestedBackend: String, tierChain: String): Selection {
        require(root.optInt("schema_version") == 2) { "unsupported model manifest schema" }
        require(root.optString("version") == "0.2.0") { "unsupported model manifest version" }
        val source = root.optJSONObject("source")
            ?: throw IllegalArgumentException("model manifest has no source provenance")
        require(source.optString("repository") == SOURCE_REPOSITORY &&
                source.optString("revision") == SOURCE_REVISION &&
                source.optString("manifest_sha256") == SOURCE_MANIFEST_SHA256) {
            "model manifest source inventory is not the reviewed snapshot"
        }

        require(requestedBackend == "qnn" || requestedBackend == "ncnn") {
            "unsupported model backend: $requestedBackend"
        }
        val requested = tierChain.split(",").map { it.trim() }
        require(requested.isNotEmpty() && requested.none { it.isEmpty() } &&
                requested.distinct().size == requested.size) {
            "invalid model tier chain"
        }
        when (requestedBackend) {
            "qnn" -> require(requested.all { it in ModelPaths.QNN_TIERS }) {
                "QNN backend cannot request a non-QNN tier"
            }
            "ncnn" -> require(requested == listOf(ModelPaths.NCNN_TIER)) {
                "NCNN backend requires the NCNN model set"
            }
        }

        val variants = root.getJSONArray("variants")
        require(variants.length() > 0) { "model manifest has no variants" }
        val available = linkedMapOf<Pair<String, String>, List<ModelDownload.Entry>>()
        for (index in 0 until variants.length()) {
            val variant = variants.getJSONObject(index)
            val backend = variant.getString("backend")
            val tier = variant.getString("tier")
            when (backend) {
                "qnn" -> require(tier in ModelPaths.QNN_TIERS) { "invalid QNN model tier: $tier" }
                "ncnn" -> require(tier == ModelPaths.NCNN_TIER) { "invalid NCNN model tier: $tier" }
                else -> throw IllegalArgumentException("unsupported model backend in manifest: $backend")
            }

            val fileArray = variant.getJSONArray("files")
            require(fileArray.length() > 0) { "empty model variant: $backend/$tier" }
            val entries = (0 until fileArray.length()).map { fileIndex ->
                val file = fileArray.getJSONObject(fileIndex)
                val remote = file.getString("name")
                require(remote.matches(Regex("[A-Za-z0-9._/-]+")) &&
                        !remote.startsWith("/") &&
                        remote.split('/').all { segment ->
                            segment.isNotBlank() && segment != "." && segment != ".."
                        }) { "invalid model path in manifest" }
                val bytes = file.getLong("bytes")
                require(bytes > 0) { "invalid model size in manifest for $remote" }
                val sha256 = file.getString("sha256")
                require(sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
                    "invalid SHA-256 in manifest for $remote"
                }
                ModelDownload.Entry(remote.substringAfterLast('/'), bytes, sha256, remote)
            }
            require(entries.map { it.name }.distinct().size == entries.size) {
                "duplicate local model filename in variant $backend/$tier"
            }
            val key = backend to tier
            require(!available.containsKey(key)) { "duplicate model variant: $backend/$tier" }
            available[key] = entries
        }

        val selectedTier = requested.firstOrNull { tier ->
            available.containsKey(requestedBackend to tier)
        } ?: throw IllegalArgumentException(
            "no $requestedBackend models published for any of " + requested.joinToString(",")
        )
        return Selection(selectedTier, available.getValue(requestedBackend to selectedTier))
    }
}
