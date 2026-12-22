package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.catalogs.pricing_parity.brand_admin.service.CycleDeadlineBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.CycleDeadline
import com.faire.proto.pricing_parity.admin.CycleDeadline.ChangeNotAllowedReason
import com.faire.proto.pricing_parity.admin.DeadlineChange
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 6, 1, 12, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CycleDeadlineBuilderTest {
    @Test
    fun `an open cycle's unchanged deadline can only move later, up to a year past it`() {
        val deadlineAt = NOW.plusDays(7)

        val deadline = build(currentDeadlineAt = deadlineAt)

        assertThat(deadline).isEqualTo(
            CycleDeadline(
                actionDeadlineAt = deadlineAt.millis,
                originalDeadlineAt = deadlineAt.millis,
                canChange = true,
                earliestAllowedDeadlineAt = deadlineAt.millis,
                latestAllowedDeadlineAt = deadlineAt.plusYears(1).millis,
                changes = listOf(),
            ),
        )
    }

    @Test
    fun `an extended deadline keeps the first change's previous deadline as the original and can't move before it`() {
        val originalDeadlineAt = NOW.plusDays(3)
        val currentDeadlineAt = NOW.plusDays(10)
        val changes = listOf(
            change(previous = originalDeadlineAt, new = NOW.plusDays(5)),
            change(previous = NOW.plusDays(5), new = currentDeadlineAt),
        )

        val deadline = build(
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = originalDeadlineAt,
            changes = changes,
        )

        assertThat(deadline.originalDeadlineAt).isEqualTo(originalDeadlineAt.millis)
        assertThat(deadline.earliestAllowedDeadlineAt).isEqualTo(originalDeadlineAt.millis)
        assertThat(deadline.changes).isEqualTo(changes)
        assertThat(deadline.canChange).isTrue()
    }

    @Test
    fun `a closed cycle's deadline can't change, before any other reason`() {
        val deadline = build(isOpen = false, currentDeadlineAt = NOW.minusDays(1), deadlineChangesEnabled = false)

        assertCannotChange(deadline, ChangeNotAllowedReason.CYCLE_CLOSED)
    }

    @Test
    fun `the deadline can't change while changes are turned off`() {
        val deadline = build(currentDeadlineAt = NOW.plusDays(7), deadlineChangesEnabled = false)

        assertCannotChange(deadline, ChangeNotAllowedReason.FEATURE_DISABLED)
    }

    @Test
    fun `the deadline can't change within 35 minutes of it`() {
        val deadline = build(currentDeadlineAt = NOW.plusMinutes(35))

        assertCannotChange(deadline, ChangeNotAllowedReason.DEADLINE_PASSED)
        assertThat(deadline.actionDeadlineAt).isEqualTo(NOW.plusMinutes(35).millis)
    }

    @Test
    fun `an open cycle without a deadline can't change it and gives no reason`() {
        val deadline = build(currentDeadlineAt = null)

        assertCannotChange(deadline, reason = null)
        assertThat(deadline.actionDeadlineAt).isNull()
        assertThat(deadline.originalDeadlineAt).isNull()
    }

    private fun assertCannotChange(deadline: CycleDeadline, reason: ChangeNotAllowedReason?) {
        assertThat(deadline.canChange).isFalse()
        assertThat(deadline.changeNotAllowedReason).isEqualTo(reason)
        assertThat(deadline.earliestAllowedDeadlineAt).isNull()
        assertThat(deadline.latestAllowedDeadlineAt).isNull()
    }

    private fun build(
        isOpen: Boolean = true,
        currentDeadlineAt: DateTime?,
        originalDeadlineAt: DateTime? = currentDeadlineAt,
        changes: List<DeadlineChange> = listOf(),
        deadlineChangesEnabled: Boolean = true,
    ): CycleDeadline = CycleDeadlineBuilder.build(
        now = NOW,
        isOpen = isOpen,
        currentDeadlineAt = currentDeadlineAt,
        originalDeadlineAt = originalDeadlineAt,
        changesOldestFirst = changes,
        deadlineChangesEnabled = deadlineChangesEnabled,
    )

    private fun change(previous: DateTime, new: DateTime): DeadlineChange = DeadlineChange(
        previousDeadlineAt = previous.millis,
        newDeadlineAt = new.millis,
        reason = "Brand asked",
        changedByUserToken = "u_1",
        changedByName = "Ada Admin",
        createdAt = NOW.minusDays(1).millis,
    )
}
