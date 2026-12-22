package com.faire.backfila.client.throttle

/** A [DatabaseHealth] one pod measured at [sampledAtMillis], shared so other pods can reuse it. */
internal data class SharedHealth(
    val health: DatabaseHealth,
    val sampledAtMillis: Long,
    val sample: String,
)

/**
 * Throttler state shared across pods. Reads return null when the state is absent or unreadable, and writes never
 * throw, so callers fall back to their own state whenever the store is unavailable.
 */
internal interface ThrottleStateStore {
    fun readHealth(resource: String): SharedHealth?

    /** Writes [health] unless the store already holds a sample at least as recent. */
    fun writeHealth(resource: String, health: SharedHealth)
}
