package com.faire.backfila.client.throttle

import java.time.Duration

/** The kind of work checking in, so metrics and policies can tell workloads apart. */
enum class ThrottleWorkload {
    BACKFILL,
}

data class ThrottleContext(
    val workload: ThrottleWorkload,
    val caller: String,
    val runId: String? = null,
)

sealed interface ThrottleDecision {
    data object Admit : ThrottleDecision
    data class Postpone(val duration: Duration) : ThrottleDecision
}

/**
 * Cooperative throttle for work that writes to the database. [checkIn] never waits out a postpone: it only answers,
 * and the caller applies a [ThrottleDecision.Postpone] in whatever way fits its runtime (backoff, reschedule,
 * redelivery).
 */
fun interface DatabaseThrottler {
    fun checkIn(context: ThrottleContext): ThrottleDecision
}
