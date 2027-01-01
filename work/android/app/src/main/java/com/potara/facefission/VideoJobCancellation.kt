package com.potara.facefission

import java.io.File

/** File cleanup used when a cancel request wins before an artifact is committed. */
internal object VideoJobCancellation {
    /**
     * Returns true when cancellation was requested and [artifact] was discarded.
     * A caller must not add the artifact to its durable job manifest after true.
     */
    fun discardIfCancelled(artifact: File, isCancelled: () -> Boolean): Boolean {
        if (!isCancelled()) return false
        if (artifact.exists() && !artifact.delete()) {
            throw IllegalStateException("could not discard cancelled video artifact: ${artifact.name}")
        }
        return true
    }
}
