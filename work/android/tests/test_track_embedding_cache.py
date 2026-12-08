from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffpipe.cpp"


class TrackEmbeddingCacheTests(unittest.TestCase):
    def setUp(self):
        self.source = CPP.read_text(encoding="utf-8")

    def test_track_owns_cached_identity_and_invalidates_it_on_reset(self):
        match = re.search(r"struct Track\s*\{(?P<body>.*?)\n\s*\};", self.source, re.S)
        self.assertIsNotNone(match, "single-face detector tracker must remain explicit")
        body = match.group("body")
        self.assertIn("bool embeddingValid = false;", body)
        self.assertIn("float embedding[512]{}", body)
        self.assertIn("float embeddingNorm[512]{}", body)
        reset = re.search(r"void reset\(\)\s*\{(?P<body>.*?)\}", body, re.S)
        self.assertIsNotNone(reset)
        self.assertIn("embeddingValid = false", reset.group("body"))

    def test_only_default_identity_blend_may_skip_recognition_on_a_good_tracked_frame(self):
        start = self.source.index("const bool useTrack =")
        end = self.source.index("faces.push_back(f);", start)
        analysis = self.source[start:end]
        self.assertIn("useTrack && tr.embeddingValid", analysis)
        self.assertIn("f.lmScore >= kTrackMinScore", analysis)
        self.assertIn("targetEmbeddingBlend == 0.0f", analysis)
        self.assertIn("0.35f - 0.70f * cfg.swapperWeight", analysis)
        self.assertIn("!hasEmbeddingDependentSelection", analysis)
        self.assertIn("p_->assignEnabled", analysis)
        self.assertIn("p_->haveReference", analysis)
        self.assertIn("!p_->lipRefs.empty()", analysis)
        reuse = analysis.index("if (reuseTrackEmbedding)")
        recognition = analysis.index('ffnn::execute(p_->n.arc, {"input"}', reuse)
        self.assertLess(reuse, recognition)
        self.assertIn("else", analysis[reuse:recognition])
        self.assertIn("msRecognise += nowMs() - t0", analysis[recognition:])

    def test_reuse_restores_both_raw_and_normalized_cached_embeddings(self):
        start = self.source.index("const bool useTrack =")
        end = self.source.index("faces.push_back(f);", start)
        analysis = self.source[start:end]
        self.assertIn("std::memcpy(f.embedding, tr.embedding, sizeof(f.embedding))", analysis)
        self.assertIn(
            "std::memcpy(f.embeddingNorm, tr.embeddingNorm, sizeof(f.embeddingNorm))",
            analysis,
        )

    def test_only_a_confident_single_face_refreshes_the_cache(self):
        start = self.source.index("if (trackPeriod > 0 && !noTrack)")
        end = self.source.index("// Not a processed frame", start)
        update = self.source[start:end]
        self.assertIn("faces.size() == 1", update)
        self.assertIn("faces[0].lmScore >= kTrackMinScore", update)
        self.assertIn("std::memcpy(tr.embedding, f.embedding, sizeof(tr.embedding))", update)
        self.assertIn(
            "std::memcpy(tr.embeddingNorm, f.embeddingNorm, sizeof(tr.embeddingNorm))",
            update,
        )
        self.assertIn("tr.embeddingValid = true", update)
        self.assertIn("tr.reset()", update)

    def test_source_analyses_cannot_seed_the_detector_or_embedding_cache(self):
        start = self.source.index("if (trackPeriod > 0 && !noTrack)")
        self.assertIn("if (trackPeriod > 0 && !noTrack)", self.source[start:])
        source_analysis = self.source[
            self.source.index("Pipeline::setSource"):
            self.source.index("Pipeline::addSource")
        ]
        self.assertIn("noTrack", source_analysis)
        self.assertIn("analyse(img, /*boxesOnly=*/false, /*noTrack=*/true)", source_analysis)

    def test_non_default_swapper_weight_keeps_current_frame_recognition(self):
        start = self.source.index("const bool useTrack =")
        end = self.source.index("faces.push_back(f);", start)
        analysis = self.source[start:end]
        self.assertIn("if (reuseTrackEmbedding)", analysis)
        self.assertIn("const float targetEmbeddingBlend = 0.35f - 0.70f * cfg.swapperWeight", analysis)
        self.assertIn("} else {", analysis)
        self.assertIn('ffnn::execute(p_->n.arc, {"input"}', analysis)
        self.assertIn("std::memcpy(f.embedding, emb[0].data(), sizeof(f.embedding))", analysis)


if __name__ == "__main__":
    unittest.main()
