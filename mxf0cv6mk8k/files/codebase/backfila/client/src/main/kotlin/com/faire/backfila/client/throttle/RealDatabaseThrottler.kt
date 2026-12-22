package com.faire.backfila.client.throttle

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class RealDatabaseThrottler @Inject constructor(
    private val signal: DatabaseHealthSignal,
    private val policy: ThrottlePolicy,
) : DatabaseThrottler {
    override fun checkIn(context: ThrottleContext): ThrottleDecision {
        val health = signal.health()
        val decision = policy.decide(health)

        val result = when (decision) {
            ThrottleDecision.Admit -> DatabaseThrottlerCheckInMetric.Result.ADMIT
            is ThrottleDecision.Postpone -> DatabaseThrottlerCheckInMetric.Result.POSTPONE
        }
        DatabaseThrottlerCheckInMetric.increment(
            DatabaseThrottlerCheckInMetric.Labels.WORKLOAD withValue context.workload,
            DatabaseThrottlerCheckInMetric.Labels.RESOURCE_NAME withValue context.caller,
            DatabaseThrottlerCheckInMetric.Labels.RESULT withValue result,
        )
        return decision
    }
}
