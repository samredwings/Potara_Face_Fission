package com.potara.facefission

/**
 * Owns media resources acquired during one render. Cleanup is reverse acquisition order;
 * stop callbacks run before release callbacks, and one vendor cleanup failure never skips
 * the remaining resources.
 */
internal class MediaResourceScope : AutoCloseable {
    private data class Resource(val stop: (() -> Unit)?, val release: () -> Unit)
    private val resources = mutableListOf<Resource>()
    private var closed = false

    fun add(release: () -> Unit, stop: (() -> Unit)? = null) {
        check(!closed) { "media resource scope is already closed" }
        resources += Resource(stop, release)
    }

    override fun close() {
        if (closed) return
        closed = true
        val owned = resources.toList().asReversed()
        resources.clear()
        owned.forEach { resource ->
            runCatching { resource.stop?.invoke() }
            runCatching { resource.release() }
        }
    }
}
