# Image-swap quality acceptance

## Purpose

The target is a natural-looking identity replacement that preserves the target photograph's
composition. "Near-perfect" is a product goal, not a result that can be inferred from a
successful model call. A build is not considered quality-accepted from one attractive sample
or from identity cosine alone.

## Current evidence

The historical Android 15 emulator run in `docs/PERFORMANCE_REPORT.md` produced a
640 × 800 PNG with source/output ArcFace cosine 0.8226 and target/output cosine 0.0651.
That confirms the output was closer to the requested source identity for that one fixture.
It is not a perceptual-quality score, a realme RMX5303 result, or a multi-face acceptance run.

## Hosted BFS versus on-device face swap

Hosted BFS is a Qwen image-generation workflow that receives the full target image and source
face reference. Its prompt requests a head-only edit and now explicitly protects the target's
head scale, body proportions, pose, clothing, furniture and background. This is a best-effort
instruction, not a pixel-level mask or guarantee: the generative model can still alter body
geometry or scene details. Every hosted output must be visually reviewed before saving.

For strict scene preservation, use the on-device Hyperswap path, whose native paste-back blends
the swapped face region into the original target frame. The hosted and on-device outputs must be
evaluated as separate pipelines and must never share one quality score.

## Required locked fixture set

Keep target, source and expected-result files together with a manifest containing a fixture ID,
model file hashes, app commit, device/build, backend, SwapOptions, detected target boxes,
selected source assignment and expected skipped faces. Do not put private user images in a
public repository; use consented, synthetic or locally held fixtures.

Minimum coverage:

- frontal and three-quarter faces; left/right yaw; pitch; expression changes;
- glasses, facial hair, bangs, hats, partial occlusion and low light;
- small and large target faces, portrait and landscape, JPEG and PNG;
- similar-looking and dissimilar-looking identities;
- one, two and five-or-more detected faces;
- one mapped face among several; all faces skipped; explicit Keep Original; mixed source slots.

## Acceptance measurements

1. **Identity transfer:** use the same pinned ArcFace model and aligned-crop procedure for
   target, source and output. Record source/output and target/output cosine for every fixture.
   Initial diagnostic gate: source/output median ≥ 0.80 and source/output must exceed
   target/output by ≥ 0.05 on at least 95% of valid fixtures. Report p10/p50/p90; never hide
   failed fixtures behind an average.
2. **Background preservation:** compare target and output outside the union of target face
   masks expanded by a small fixed safety margin. Record changed-pixel ratio and MAE. The
   background, body, clothing, furniture and scene must not be regenerated or geometrically
   changed by the local face-swap path.
3. **Geometry and expression:** output face center, scale, eye line, jaw contour and head pose
   remain anchored to the target. Flag stretched faces, enlarged heads, changed body ratios,
   duplicate or missing faces, and landmarks outside the target-face ROI.
4. **Mask boundary:** record a crop of the mask edge and a colour/gradient discontinuity score.
   Review halos, hard seams, colour-temperature mismatch and skin-tone discontinuity.
5. **Skipped faces:** every detected face without an explicit source assignment must remain
   unchanged. Compare its ROI and surrounding background with the input and assert that the
   native swap count excludes it.
6. **Delivery integrity:** the PNG dimensions match the target, the saved PNG reopens, and
   output bytes are the exact preview/export result rather than a second lossy re-encode.

## Tuning rules

- Keep detector, landmark, swapper, enhancer and mask model hashes fixed while changing one
  parameter at a time.
- Do not raise swap weight, mask blur, padding or pixel boost globally without a complete
  fixture comparison. These values affect different failure modes and can trade likeness,
  seams, coverage and detail against one another.
- Treat face enhancement as a separate pass. Measure identity drift before enabling or
  increasing it.
- Do not replace the detector or swapper until landmark parity, licensing, memory and quality
  results are recorded against the same fixtures.
- Preserve the original target and source files. Save before/after comparisons and record the
  exact app commit, options, backend and model hashes for every tuning run.

## Release gate

A release candidate must pass the locked fixture set on both a reproducible emulator baseline
and the target Android handset. A single score or successful inference is insufficient.
Until representative failing before/source/after images are available and the above tests pass,
quality improvements remain under investigation; no "near-perfect" claim is made.
