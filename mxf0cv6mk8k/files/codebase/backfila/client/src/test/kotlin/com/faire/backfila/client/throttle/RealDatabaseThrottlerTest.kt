package com.faire.backfila.client.throttle

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

private val CONTEXT = ThrottleContext(workload = ThrottleWorkload.BACKFILL, caller = "com.faire.ExampleBackfill")

@TagProductArea(ProductArea.BACKFILA)
internal class RealDatabaseThrottlerTest {
    @Test
    fun `the signal's health is passed to the policy and its decision is returned`() {
        val seen = mutableListOf<DatabaseHealth>()
        val postpone = ThrottleDecision.Postpone(Duration.ofSeconds(30))
        val policy = ThrottlePolicy { health ->
            seen += health
            postpone
        }

        assertThat(RealDatabaseThrottler({ DatabaseHealth.DEGRADED }, policy).checkIn(CONTEXT)).isEqualTo(postpone)
        assertThat(seen).containsExactly(DatabaseHealth.DEGRADED)
    }

    @Test
    fun `an admitting policy admits`() {
        val throttler = RealDatabaseThrottler({ DatabaseHealth.HEALTHY }, { ThrottleDecision.Admit })
        assertThat(throttler.checkIn(CONTEXT)).isEqualTo(ThrottleDecision.Admit)
    }
}
