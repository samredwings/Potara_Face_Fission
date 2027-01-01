package com.potara.facefission

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelManifestPolicyTest {
    private fun file(name: String = "model.bin", bytes: Long = 12L) = JSONObject()
        .put("name", name).put("bytes", bytes).put("sha256", "a".repeat(64))

    private fun variant(backend: String, tier: String, vararg files: JSONObject) = JSONObject()
        .put("backend", backend).put("tier", tier)
        .put("files", JSONArray().apply { files.forEach { put(it) } })

    private fun root(vararg variants: JSONObject) = JSONObject()
        .put("schema_version", 2).put("version", "0.2.0")
        .put("source", JSONObject()
            .put("repository", "AbrahamPJ/facefusion-mobile-models")
            .put("revision", "bf745b3de393a947270a109c10d4d7dfaadbfe26")
            .put("manifest_sha256", "58bb02590be77a7f1ba6776674bf9e7c3d2d4d2a90441d44fea9a22138d757d9"))
        .put("variants", JSONArray().apply { variants.forEach { put(it) } })

    @Test fun qnnSelectsFirstPublishedTierOnlyFromQnnVariants() {
        val parsed = ModelManifestPolicy.resolve(
            root(
                variant("ncnn", "ncnn",
                    file("ncnn/yoloface_8n_b1.ncnn.param"),
                    file("ncnn/yoloface_8n_b1.ncnn.bin")),
                variant("qnn", "v73", file("model_v73.bin"))
            ), "qnn", "v81,v73,v68"
        )
        assertEquals("v73", parsed.tier)
        assertEquals(listOf("model_v73.bin"), parsed.entries.map { it.name })
    }

    @Test fun ncnnSelectsOnlyTheNcnnVariant() {
        val parsed = ModelManifestPolicy.resolve(
            root(
                variant("qnn", "v81", file("model_v81.bin")),
                variant("ncnn", "ncnn", file("ncnn/yoloface_8n_b1.ncnn.param"), file("ncnn/yoloface_8n_b1.ncnn.bin"))
            ), "ncnn", "ncnn"
        )
        assertEquals("ncnn", parsed.tier)
        assertTrue(parsed.entries.all { it.name.endsWith(".ncnn.param") || it.name.endsWith(".ncnn.bin") })
    }

    @Test(expected = IllegalArgumentException::class)
    fun qnnCannotRequestNcnnTier() {
        ModelManifestPolicy.resolve(root(variant("ncnn", "ncnn", file())), "qnn", "ncnn")
    }

    @Test(expected = IllegalArgumentException::class)
    fun ncnnCannotRequestQnnTier() {
        ModelManifestPolicy.resolve(root(variant("qnn", "v81", file())), "ncnn", "v81")
    }

    @Test(expected = IllegalArgumentException::class)
    fun legacyManifestSchemaIsRejected() {
        ModelManifestPolicy.resolve(JSONObject().put("version", "0.1.0").put("tiers", JSONObject()), "qnn", "v81")
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedBackendTierCombinationIsRejected() {
        ModelManifestPolicy.resolve(root(variant("qnn", "ncnn", file())), "qnn", "v81")
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateBackendTierVariantIsRejected() {
        ModelManifestPolicy.resolve(
            root(variant("qnn", "v81", file("one.bin")), variant("qnn", "v81", file("two.bin"))),
            "qnn", "v81"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateLocalBasenameIsRejected() {
        ModelManifestPolicy.resolve(
            root(variant("ncnn", "ncnn", file("ncnn/one/model.bin"), file("ncnn/two/model.bin"))),
            "ncnn", "ncnn"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun pathTraversalIsRejected() {
        ModelManifestPolicy.resolve(root(variant("qnn", "v81", file("models/../escape.bin"))), "qnn", "v81")
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedFileDigestIsRejected() {
        ModelManifestPolicy.resolve(root(variant("qnn", "v81", file().put("sha256", "bad"))), "qnn", "v81")
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownBackendIsRejected() {
        ModelManifestPolicy.resolve(root(variant("cpu", "v81", file())), "qnn", "v81")
    }
}
