package com.faire.backfila.client.throttle

import com.faire.backfila.client.throttle.DatabaseHealth.DEGRADED
import com.faire.backfila.client.throttle.DatabaseHealth.HEALTHY
import com.faire.backfila.client.throttle.DatabaseHealth.UNHEALTHY
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

private val ONE_MINUTE: Duration = Duration.ofMinutes(1)
private val OPEN: Duration = Duration.ZERO

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillBatchThrottlePolicyTest {
    @Test
    fun `starts open and stays there while the database is healthy`() {
        assertThat(minuteByMinute(HEALTHY, HEALTHY, HEALTHY)).containsOnly(OPEN)
    }

    @Test
    fun `an unhealthy database pauses immediately`() {
        val policy = policy(TestClock())
        assertThat(policy.pauseFor(HEALTHY)).isEqualTo(OPEN)
        assertThat(policy.pauseFor(UNHEALTHY)).isEqualTo(seconds(15))
    }

    @Test
    fun `pauses grow each minute the database stays unhealthy up to a minute`() {
        assertThat(minuteByMinute(UNHEALTHY, UNHEALTHY, UNHEALTHY, UNHEALTHY)).containsExactly(
            seconds(15),
            seconds(30),
            seconds(60),
            seconds(60),
        )
    }

    @Test
    fun `a healthy database shortens pauses one step per minute`() {
        assertThat(minuteByMinute(UNHEALTHY, UNHEALTHY, UNHEALTHY, HEALTHY, HEALTHY, HEALTHY, HEALTHY, HEALTHY, HEALTHY))
            .containsExactly(
                seconds(15),
                seconds(30),
                seconds(60),
                seconds(30),
                seconds(15),
                seconds(5),
                seconds(2),
                OPEN,
                OPEN,
            )
    }

    @Test
    fun `a degraded database slows open backfills to five second pauses`() {
        assertThat(minuteByMinute(DEGRADED, DEGRADED, DEGRADED)).containsExactly(
            seconds(2),
            seconds(5),
            seconds(5),
        )
    }

    @Test
    fun `a degraded database shortens unhealthy pauses down to five seconds`() {
        assertThat(minuteByMinute(UNHEALTHY, UNHEALTHY, DEGRADED, DEGRADED, DEGRADED)).containsExactly(
            seconds(15),
            seconds(30),
            seconds(15),
            seconds(5),
            seconds(5),
        )
    }

    @Test
    fun `an unhealthy database during recovery pauses without waiting a step`() {
        val clock = TestClock()
        val policy = policy(clock)
        listOf(UNHEALTHY, HEALTHY).forEach { health ->
            policy.pauseFor(health)
            clock.advance(ONE_MINUTE)
        }
        assertThat(policy.pauseFor(HEALTHY)).isEqualTo(seconds(2))
        assertThat(policy.pauseFor(UNHEALTHY)).isEqualTo(seconds(15))
    }

    @Test
    fun `repeated check-ins within a minute do not move the ladder`() {
        val clock = TestClock()
        val policy = policy(clock)
        policy.pauseFor(UNHEALTHY)
        clock.advance(Duration.ofSeconds(59))
        assertThat(policy.pauseFor(UNHEALTHY)).isEqualTo(seconds(15))
        assertThat(policy.pauseFor(HEALTHY)).isEqualTo(seconds(15))
    }

    @Test
    fun `a change in health waits for the next tick even after the ladder has rested at its target`() {
        val clock = TestClock()
        val policy = policy(clock)
        policy.pauseFor(HEALTHY)
        clock.advance(ONE_MINUTE)
        policy.pauseFor(HEALTHY)
        clock.advance(Duration.ofSeconds(30))
        assertThat(policy.pauseFor(DEGRADED)).isEqualTo(OPEN)
        clock.advance(Duration.ofSeconds(30))
        assertThat(policy.pauseFor(DEGRADED)).isEqualTo(seconds(2))
    }

    @Test
    fun `an open step admits`() {
        assertThat(policy(TestClock()).decide(HEALTHY)).isEqualTo(ThrottleDecision.Admit)
    }

    @Test
    fun `a paused step postpones by a pause jittered within a fifth of the step`() {
        val randoms = TestRandoms.create(RealRandoms())
        randoms.enqueueNextLongValues(13_000L)
        val policy = policy(TestClock(), randoms)

        assertThat(policy.decide(UNHEALTHY)).isEqualTo(ThrottleDecision.Postpone(Duration.ofMillis(13_000L)))
        assertThat(randoms.lastNextLongRange).isEqualTo(12_000L to 18_000L)
    }

    /** Asks the policy for its pause once per health reading, one minute apart. */
    private fun minuteByMinute(vararg readings: DatabaseHealth): List<Duration> {
        val clock = TestClock()
        val policy = policy(clock)
        return readings.map { health ->
            val pause = policy.pauseFor(health)
            clock.advance(ONE_MINUTE)
            pause
        }
    }

    private fun policy(
        clock: TestClock,
        randoms: TestRandoms = TestRandoms.create(RealRandoms()),
    ): BackfillBatchThrottlePolicy = BackfillBatchThrottlePolicy(clock, randoms)

    private fun seconds(seconds: Long): Duration = Duration.ofSeconds(seconds)
}
