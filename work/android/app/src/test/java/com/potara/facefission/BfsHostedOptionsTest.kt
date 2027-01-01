package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BfsHostedOptionsTest {
    @Test fun defaultsMatchTheOfficialTurboSpace() {
        val options = BfsHosted.Options()
        assertEquals(BfsHosted.TURBO, options.baseModel)
        assertEquals(6, options.steps)
        assertEquals(1536, options.resolution)
        assertEquals(1.0f, options.loraScale)
        assertEquals(true, options.randomizeSeed)
        assertEquals(BfsHosted.DEFAULT_PROMPT, options.prompt)
    }

    @Test fun defaultPromptLocksTargetBodyGeometryAndSceneAsExplicitlyAsPossible() {
        val prompt = BfsHosted.DEFAULT_PROMPT.lowercase()
        for (required in listOf(
            "immutable target photograph", "identity reference", "head center",
            "exact body proportions", "legs", "clothing", "furniture",
            "background", "same position and scale", "original image width and height",
            "do not add, remove or move",
        )) {
            org.junit.Assert.assertTrue("default prompt must include: $required",
                prompt.contains(required))
        }
    }

    @Test fun baseModeSupportsQualityDefaultAndBothModesRespectTheirRanges() {
        assertEquals(30, BfsHosted.Options(baseModel = BfsHosted.BASE,
            steps = BfsHosted.DEFAULT_BASE_STEPS).validated().steps)
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(steps = 30).validated()
        }
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(baseModel = BfsHosted.BASE, steps = 51).validated()
        }
    }

    @Test fun resolutionLoraSeedAndPromptAreBounded() {
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(resolution = 4096).validated()
        }
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(loraScale = 1.6f).validated()
        }
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(seed = Long.MAX_VALUE).validated()
        }
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.Options(prompt = "x".repeat(4097)).validated()
        }
    }

    @Test fun resultSamplingIsBoundedAndHandlesExtremeDimensions() {
        assertEquals(1, BfsHosted.ResultImagePolicy.sampleSize(2048, 4096))
        assertEquals(2, BfsHosted.ResultImagePolicy.sampleSize(8192, 4096))
        assertThrows(IllegalArgumentException::class.java) {
            BfsHosted.ResultImagePolicy.sampleSize(0, 100)
        }
    }
}
