package com.faire.backfila.client.throttle

/** How a database resource is doing, independent of which signal measured it. */
enum class DatabaseHealth {
    /** Throttled work may ramp back up. */
    HEALTHY,

    /** Not yet harmful, but not recovered either; throttled work should hold where it is. */
    DEGRADED,

    /** Harmful; throttled work should stop. */
    UNHEALTHY,
}

/** Measures one database resource and reports its [DatabaseHealth]. Knows nothing about who is throttled. */
fun interface DatabaseHealthSignal {
    fun health(): DatabaseHealth
}
