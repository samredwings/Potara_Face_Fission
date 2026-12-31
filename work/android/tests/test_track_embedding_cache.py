from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffpipe.cpp"
JAVA = ROOT / "app/src/main/java/com/facefusion/mobile"


class TrackEmbeddingCacheTests(unittest.TestCase):
    def setUp(self):
        self.source = CPP.read_text(encoding="utf-8")
        self.assignment_policy = (JAVA / "FaceAssignmentPolicy.kt").read_text(encoding="utf-8")
        self.preview = (JAVA / "PreviewEngine.kt").read_text(encoding="utf-8")
        self.runner = (JAVA / "VideoJobRunner.kt").read_text(encoding="utf-8")

    def recogniser_analysis(self):
        start = self.source.index("const bool useTrack =")
        recogniser = self.source.index("// The default face-swapper weight", start)
        end = self.source.index("faces.push_back(f);", recogniser)
        return self.source[start:end]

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
        analysis = self.recogniser_analysis()
        self.assertIn("useTrack && tr.embeddingValid", analysis)
        self.assertIn("f.lmScore >= kTrackMinScore", analysis)
        self.assertIn("targetEmbeddingBlend == 0.0f", analysis)
        self.assertIn("0.35f - 0.70f * cfg.swapperWeight", analysis)
        self.assertIn("!hasEmbeddingDependentSelection", analysis)
        self.assertIn("p_->assignEnabled", analysis)
        self.assertIn("p_->haveReference", analysis)
        self.assertIn("hasLipReferences", analysis)
        reuse = analysis.index("if (reuseTrackEmbedding)")
        recognition = analysis.index('ffnn::execute(p_->n.arc, {"input"}', reuse)
        self.assertLess(reuse, recognition)
        self.assertIn("else", analysis[reuse:recognition])
        self.assertIn("msRecognise += nowMs() - t0", analysis[recognition:])

    def test_reuse_restores_both_raw_and_normalized_cached_embeddings(self):
        analysis = self.recogniser_analysis()
        self.assertIn("std::memcpy(f.embedding, tr.embedding, sizeof(f.embedding))", analysis)
        self.assertIn(
            "std::memcpy(f.embeddingNorm, tr.embeddingNorm, sizeof(f.embeddingNorm))",
            analysis,
        )

    def test_only_a_confident_single_face_refreshes_the_cache(self):
        start = self.source.index("if (trackPeriod > 0 && !noTrack && !boxesOnly && !needsFreshDetection)")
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
        start = self.source.index("if (trackPeriod > 0 && !noTrack && !boxesOnly && !needsFreshDetection)")
        self.assertIn("if (trackPeriod > 0 && !noTrack && !boxesOnly && !needsFreshDetection)", self.source[start:])
        source_analysis = self.source[
            self.source.index("Pipeline::setSource"):
            self.source.index("Pipeline::addSource")
        ]
        self.assertIn("noTrack", source_analysis)
        self.assertIn("analyse(img, /*boxesOnly=*/false, /*noTrack=*/true)", source_analysis)

    def test_non_default_swapper_weight_keeps_current_frame_recognition(self):
        analysis = self.recogniser_analysis()
        self.assertIn("if (reuseTrackEmbedding)", analysis)
        self.assertIn("const float targetEmbeddingBlend = 0.35f - 0.70f * cfg.swapperWeight", analysis)
        self.assertIn("} else {", analysis)
        self.assertIn('ffnn::execute(p_->n.arc, {"input"}', analysis)
        self.assertIn("std::memcpy(f.embedding, emb[0].data(), sizeof(f.embedding))", analysis)


    def test_swap_assignment_skips_untagged_faces_but_live_keeps_legacy_default(self):
        start = self.source.index("int Pipeline::Impl::sourceForFace")
        end = self.source.index("Apply a brush to the SELECTED live person", start)
        resolve = self.source[start:end]
        self.assertIn("assignUnassignedSkip ? kNoSource : assignDefaultSource", resolve)
        toggle = self.source[self.source.index("void Pipeline::setFaceAssignEnabled"):
                             self.source.index("bool Pipeline::selectedFaceBox")]
        self.assertIn("assignUnassignedSkip = false", toggle)
        self.assertIn("void Pipeline::setFaceAssignUnassignedSkip(bool skip)", self.source)
        self.assertIn("assignUnassignedSkip = skip && p_->assignEnabled", self.source)

    def test_optional_swap_assignments_are_skipped_in_preview_and_video(self):
        self.assertIn("assignments.keys.any { it !in 0 until personCount }",
                      self.assignment_policy)
        self.assertNotIn("assignments.keys != (0 until personCount).toSet()",
                          self.assignment_policy)
        self.assertIn("NativePipe.setFaceAssignUnassignedSkip(assignEnabled)", self.preview)
        self.assertIn("NativePipe.setFaceAssignUnassignedSkip(job.faceAssignMode)", self.runner)
        resolver = self.source.split("int Pipeline::Impl::sourceForFace", 1)[1].split(
            "Apply a brush to the SELECTED live person", 1
        )[0]
        self.assertIn("assignUnassignedSkip ? kNoSource : assignDefaultSource", resolver)

    def test_per_person_swap_assignments_override_largest_only_selector(self):
        # Swap assignment mode must let every detection reach sourceForFace;
        # the general one-face preference must not filter before identity matching.
        face_selectors = re.findall(
            r"if\\s*\\(\\s*!byReference\\s*&&\\s*cfg\\.swapLargestOnly\\s*&&\\s*!p_->assignUnassignedSkip\\s*\\)",
            self.source,
        )
        self.assertEqual(3, len(face_selectors))
        lip_selectors = re.findall(
            r"if\\s*\\(\\s*!byLipReference\\s*&&\\s*!byReference\\s*&&\\s*cfg\\.swapLargestOnly\\s*&&\\s*!p_->assignUnassignedSkip\\s*\\)",
            self.source,
        )
        self.assertEqual(1, len(lip_selectors))

    def test_single_face_tracker_cannot_hide_faces_in_multi_face_modes(self):
        start = self.source.index("const bool needsFreshDetection =")
        end = self.source.index("if (useTrack)", start)
        guard = self.source[start:end]
        self.assertIn("!cfg.swapLargestOnly", guard)
        self.assertIn("p_->haveReference", guard)
        self.assertIn("p_->assignEnabled", guard)
        self.assertIn("hasLipReferences", guard)
        self.assertIn("!boxesOnly && !noTrack", guard)


if __name__ == "__main__":
    unittest.main()
