package com.faire.backfila.client

object RunningInBackfillIndicator {
    private val threadLocal = ThreadLocal<String>()

    fun inBackfill(): Boolean = threadLocal.get() != null

    /** The class name of the backfill running on this thread, or null outside a backfill. */
    fun backfillName(): String? = threadLocal.get()

    internal fun setInBackfill(backfillName: String) {
        threadLocal.set(backfillName)
    }

    internal fun clearInBackfill() {
        threadLocal.remove()
    }
}
