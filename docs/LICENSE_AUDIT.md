# Licence audit

## Current status

This is a preliminary inventory based on the pinned upstream README and model references.
It is not a legal determination and does not replace reviewing the full licence text and
the terms that accompany each exact model file before use or redistribution.

## Application source

The pinned upstream README identifies the project as built on FaceFusion under
**OpenRAIL-AS**, which carries use restrictions:
https://github.com/facefusion/facefusion/blob/master/LICENSE.md

The upstream README explicitly states that the software must not be used on real people
without their consent. That restriction remains applicable to this fork. Removing the
content-classification model does not remove the consent requirement or grant additional
rights.

## Model weights

The pinned upstream README identifies these model terms:

| Model | Upstream-stated terms |
|---|---|
| `yoloface_8n` | GPL-3.0 |
| `arcface_w600k_r50` | Non-Commercial |
| `inswapper_128` | Non-Commercial |
| `hyperswap_1a_256` | ResearchRAIL |
| `2dfan4_heatmaps` (2DFAN4) | MIT (vendor breadbread1984; converter PINTO0309, per FaceFusion catalogue) |
| `gpen_ncnn` (GPEN) | Non-Commercial (vendor yangxy, per FaceFusion catalogue) |
| LivePortrait | MIT, by Kuaishou's KwaiVGI |
| BFS LoRA `Alissonerdx/BFS-Best-Face-Swap` | MIT on its model card; **not** a blanket licence for the hosted workflow or base model |
| Qwen Image 2.1 / optional Viggle turbo LoRA used by hosted BFS | Qwen Research License, non-commercial; check the exact model revision and terms |
| `hugging-apps/bfs-best-face-swap` Space source | No licence detected in the inspected card; public hosting is not permission to reuse its code |

The upstream model repository is:
https://huggingface.co/AbrahamPJ/facefusion-mobile-models

Model weights are not bundled in this repository. A source-code licence does not
automatically permit redistribution of converted model weights. Check the exact licence,
attribution, source, and redistribution terms for every model used by a build.

## Required before release

- Review the complete OpenRAIL-AS licence and any applicable FaceFusion use restrictions.
- Verify the licence of every model file included in the selected runtime tier.
- Confirm whether the intended distribution and use are permitted by each model's terms.
- Preserve upstream copyright, contributor, and app-icon attribution.
- Do not commit model weights, proprietary Qualcomm SDK files, private signing keys, or
  user media.

## Additional runtime assets and hosted workflows (checked 2026-12-04)

FaceFusion's [official model licence catalogue](https://docs.facefusion.io/introduction/licenses)
identifies 2DFAN4 as MIT and GPEN as Non-Commercial. The converted NCNN files inherit the
upstream weight terms; conversion does not make them relicensed. Confirm the model vendor's
exact licence and redistribution permission against each manifest hash before bundling.

The optional hosted BFS route uses the `hugging-apps/bfs-best-face-swap` Space. Its source
card did not expose a reusable code licence in the inspection; do not copy/rehost that code
without permission. The BFS LoRA card itself lists MIT, while the Qwen Image 2.1 base and
optional Viggle turbo LoRA are stated to be under the Qwen Research License (non-commercial).
A permissive LoRA licence does not override the base-model terms. Hosted use transmits user
images to Hugging Face and requires informed, explicit consent; see the in-app warning and
`BfsHosted` preflight. The Space is pinned at Hub revision `eae055aaafa6f4f0c0bea9b1e02975c3f2882092`;
preflight fails closed before copying/uploading images if the public revision changes. Review
its source and terms, then update the pin deliberately rather than following `main` silently.

Sources:

- https://docs.facefusion.io/introduction/licenses
- https://huggingface.co/AbrahamPJ/facefusion-mobile-models
- https://huggingface.co/Alissonerdx/BFS-Best-Face-Swap
- https://huggingface.co/spaces/hugging-apps/bfs-best-face-swap
- https://huggingface.co/Qwen/Qwen-Image-2.1

No root `LICENSE` is asserted in this change: application source, converted model weights,
icons, and hosted model components have different provenance and terms. This audit and
NOTICE preserve attribution but are not a licence grant. Resolve the source-code licence
with upstream before creating a blanket project licence or distributing a signed bundle.
