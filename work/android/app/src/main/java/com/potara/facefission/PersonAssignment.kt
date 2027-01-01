package com.potara.facefission

/**
 * Keep each displayed face thumbnail attached to the exact detector box it came from.
 *
 * Crop failure is allowed (for example, a degenerate box at the frame edge), but dropping
 * only the thumbnail would compact the UI row while leaving the box list untouched. Then
 * tapping displayed Person 2 would send Person 3's box to native assignment, or vice versa.
 */
internal fun <B, T> pairFaceBoxesWithThumbnails(
    boxes: List<B>,
    thumbnailFor: (B) -> T?,
): List<Pair<B, T>> = boxes.mapNotNull { box ->
    thumbnailFor(box)?.let { thumbnail -> box to thumbnail }
}
