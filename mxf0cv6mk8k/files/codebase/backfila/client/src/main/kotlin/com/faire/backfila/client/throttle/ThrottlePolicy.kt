package com.faire.backfila.client.throttle

/** Decides how throttled work reacts to [DatabaseHealth]. Knows nothing about how the health was measured. */
fun interface ThrottlePolicy {
    fun decide(health: DatabaseHealth): ThrottleDecision
}
