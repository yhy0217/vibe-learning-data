package com.faire.backfila.client.throttle

import com.faire.backfila.BackfilaSetting
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FakeSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

private const val ALLOWED = "com.faire.ExampleBackfill"
private const val BACKFILL_ID = "run-1"
private val POSTPONE = Duration.ofSeconds(30)

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillBatchCheckInTest {
    private val settings = FakeSettings.create(definitions = setOf(BackfilaSetting)).apply {
        writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES, listOf(ALLOWED))
    }
    private val checkIns = mutableListOf<ThrottleContext>()

    @Test
    fun `ineligible batches do not check in`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = checkInAnswering(ThrottleDecision.Postpone(POSTPONE))

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = true)).isNull()
        assertThat(checkIn.backoffFor("com.faire.OtherBackfill", BACKFILL_ID, dryRun = false)).isNull()
        assertThat(checkIns).isEmpty()
    }

    @Test
    fun `batches do not check in when the throttler is disabled`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENABLED, false)
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = checkInAnswering(ThrottleDecision.Postpone(POSTPONE))

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isNull()
        assertThat(checkIns).isEmpty()
    }

    @Test
    fun `batches do not check in when the allowlist is empty`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES, listOf())
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = checkInAnswering(ThrottleDecision.Postpone(POSTPONE))

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isNull()
        assertThat(checkIns).isEmpty()
    }

    @Test
    fun `shadow mode checks in but runs a postponed batch`() {
        val checkIn = checkInAnswering(ThrottleDecision.Postpone(POSTPONE))

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isNull()
        assertThat(checkIns).containsExactly(
            ThrottleContext(workload = ThrottleWorkload.BACKFILL, caller = ALLOWED, runId = BACKFILL_ID),
        )
    }

    @Test
    fun `enforced mode backs off a postponed batch`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = checkInAnswering(ThrottleDecision.Postpone(POSTPONE))

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isEqualTo(POSTPONE)
    }

    @Test
    fun `enforced mode runs an admitted batch`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = checkInAnswering(ThrottleDecision.Admit)

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isNull()
        assertThat(checkIns).hasSize(1)
    }

    @Test
    fun `a failing check-in runs the batch`() {
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val checkIn = BackfillBatchCheckIn(settings) { error("throttler unavailable") }

        assertThat(checkIn.backoffFor(ALLOWED, BACKFILL_ID, dryRun = false)).isNull()
    }

    private fun checkInAnswering(decision: ThrottleDecision) = BackfillBatchCheckIn(settings) { context ->
        checkIns += context
        decision
    }
}
