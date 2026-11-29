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
| LivePortrait | MIT, by Kuaishou's KwaiVGI |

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
