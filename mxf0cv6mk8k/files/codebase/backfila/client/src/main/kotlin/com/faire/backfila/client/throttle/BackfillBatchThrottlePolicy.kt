package com.faire.backfila.client.throttle

import com.faire.common.Randoms
import com.faire.common.RealRandoms
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BACKFILA)

private val STEP_INTERVAL: Duration = Duration.ofMinutes(1)

/**
 * How long a partition pauses after each backfill batch at each step, from fully open to the deepest throttle. Each
 * [DatabaseHealth] has a target step, and the ladder moves one step per [STEP_INTERVAL] toward it:
 * [DatabaseHealth.HEALTHY] toward fully open, [DatabaseHealth.DEGRADED] toward [DEGRADED_STEP], and
 * [DatabaseHealth.UNHEALTHY] toward the deepest throttle, so pauses grow with the length of an incident and shrink
 * gradually once it ends. [DatabaseHealth.UNHEALTHY] also jumps straight to [FIRST_UNHEALTHY_STEP].
 */
private val LADDER: List<Duration> = listOf(
    Duration.ZERO,
    Duration.ofSeconds(2),
    Duration.ofSeconds(5), // DEGRADED_STEP
    Duration.ofSeconds(15), // FIRST_UNHEALTHY_STEP
    Duration.ofSeconds(30),
    Duration.ofSeconds(60),
)

private const val DEGRADED_STEP = 2
private const val FIRST_UNHEALTHY_STEP = 3

/** Each pause is drawn from this fraction either side of its step, so partitions do not pause in lockstep. */
private const val JITTER_FRACTION = 0.2

@Singleton
@TagProductArea(ProductArea.BACKFILA)
internal class BackfillBatchThrottlePolicy(
    private val clock: Clock,
    private val randoms: Randoms,
) : ThrottlePolicy {
    // Not every injector that installs BackfilaModule binds Randoms, and BackfilaModule can't bind it without clashing
    // with the ones that do.
    @Inject
    constructor(clock: Clock) : this(clock, RealRandoms())

    private val lock = Any()
    private var stepIndex = 0
    private var lastTickAtMillis = 0L

    override fun decide(health: DatabaseHealth): ThrottleDecision {
        val pause = pauseFor(health)
        if (pause.isZero) {
            return ThrottleDecision.Admit
        }
        val jitterMillis = (pause.toMillis() * JITTER_FRACTION).toLong()
        val pauseMillis = randoms.nextLongBetween(pause.toMillis() - jitterMillis, pause.toMillis() + jitterMillis)
        return ThrottleDecision.Postpone(Duration.ofMillis(pauseMillis))
    }

    /** Moves along the ladder for [health] and returns the current step's pause, before jitter. */
    fun pauseFor(health: DatabaseHealth): Duration = synchronized(lock) {
        val nowMillis = clock.currentTimeMillis()
        // Steps past FIRST_UNHEALTHY_STEP are the escalated pauses, so jumping there again would undo escalation.
        if (health == DatabaseHealth.UNHEALTHY && stepIndex < FIRST_UNHEALTHY_STEP) {
            moveTo(FIRST_UNHEALTHY_STEP, health)
            lastTickAtMillis = nowMillis
        } else if (nowMillis - lastTickAtMillis >= STEP_INTERVAL.toMillis()) {
            moveTo(oneStepToward(targetStep(health)), health)
            lastTickAtMillis = nowMillis
        }
        LADDER[stepIndex]
    }

    private fun oneStepToward(target: Int): Int = when {
        stepIndex < target -> stepIndex + 1
        stepIndex > target -> stepIndex - 1
        else -> stepIndex
    }

    private fun targetStep(health: DatabaseHealth): Int = when (health) {
        DatabaseHealth.HEALTHY -> 0
        DatabaseHealth.DEGRADED -> DEGRADED_STEP
        DatabaseHealth.UNHEALTHY -> LADDER.lastIndex
    }

    private fun moveTo(next: Int, health: DatabaseHealth) {
        if (next == stepIndex) {
            return
        }
        logger.info(
            "Backfill batch throttle step changed",
            CustomLogDetails.metadata(
                "health" to health.name,
                "fromStep" to stepIndex,
                "toStep" to next,
                "pauseMs" to LADDER[next].toMillis(),
            ),
        )
        stepIndex = next
    }
}
