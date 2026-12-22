package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.brand_admin.service.CycleActivityBuilder
import com.faire.catalogs.pricing_parity.brand_admin.service.CycleActivityInput
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppeal
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealKind
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.CycleEvent
import com.faire.proto.pricing_parity.admin.DeadlineChange
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import com.faire.proto.pricing_parity.admin.CycleAppeal as CycleAppealProto

private val WINDOW_START = DateTime(2026, 6, 1, 12, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CycleActivityBuilderTest {
    @Test
    fun `builds a closed MSRP cycle's activity oldest first, leaving out emails sent outside its window`() {
        val windowEnd = WINDOW_START.plusDays(20)
        val change = DeadlineChange(
            previousDeadlineAt = WINDOW_START.plusDays(7).millis,
            newDeadlineAt = WINDOW_START.plusDays(14).millis,
            reason = "Brand asked for more time",
            changedByUserToken = "u_admin",
            changedByName = "Ada Admin",
            createdAt = WINDOW_START.plusDays(5).millis,
        )

        val events = CycleActivityBuilder.build(
            input(
                windowEnd = windowEnd,
                closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
                ingestionRuns = listOf(
                    CycleActivityInput.IngestionRun(ingestedAt = WINDOW_START.plusDays(3), issueCount = 4),
                    CycleActivityInput.IngestionRun(ingestedAt = WINDOW_START, issueCount = 12),
                ),
                originalDeadlineAt = WINDOW_START.plusDays(7),
                deadlineChanges = listOf(change),
                outreachEmailSentAts = listOf(WINDOW_START.minusDays(10), WINDOW_START.plusHours(1)),
                reminderEmailSentAts = listOf(WINDOW_START.plusDays(6), windowEnd.plusDays(1)),
            ),
        )

        assertThat(events).containsExactly(
            CycleEvent(type = CycleEvent.Type.CYCLE_OPENED, occurredAt = WINDOW_START.millis),
            CycleEvent(
                type = CycleEvent.Type.ISSUES_INGESTED,
                occurredAt = WINDOW_START.millis,
                detail = "12 issues ingested",
            ),
            CycleEvent(
                type = CycleEvent.Type.DEADLINE_SET,
                occurredAt = WINDOW_START.plusHours(1).millis,
                detail = "2026-06-08",
            ),
            CycleEvent(type = CycleEvent.Type.OUTREACH_EMAIL_SENT, occurredAt = WINDOW_START.plusHours(1).millis),
            CycleEvent(
                type = CycleEvent.Type.ISSUES_INGESTED,
                occurredAt = WINDOW_START.plusDays(3).millis,
                detail = "4 issues ingested",
            ),
            CycleEvent(
                type = CycleEvent.Type.DEADLINE_CHANGED,
                occurredAt = change.createdAt,
                actorUserToken = "u_admin",
                actorName = "Ada Admin",
                detail = "Brand asked for more time",
            ),
            CycleEvent(type = CycleEvent.Type.REMINDER_EMAIL_SENT, occurredAt = WINDOW_START.plusDays(6).millis),
            CycleEvent(
                type = CycleEvent.Type.CYCLE_CLOSED,
                occurredAt = windowEnd.millis,
                detail = "All remediated before deadline",
            ),
        )
    }

    @Test
    fun `sets the deadline at the window start when no outreach went out in the window`() {
        val events = CycleActivityBuilder.build(input(originalDeadlineAt = WINDOW_START.plusDays(7)))

        assertThat(events.single { it.type == CycleEvent.Type.DEADLINE_SET }.occurredAt).isEqualTo(WINDOW_START.millis)
    }

    @Test
    fun `falls back to the first ingestion when a cycle has no recorded batch runs`() {
        val events = CycleActivityBuilder.build(input(firstIngestion = WINDOW_START.plusHours(2)))

        assertThat(events).containsExactly(
            CycleEvent(type = CycleEvent.Type.CYCLE_OPENED, occurredAt = WINDOW_START.millis),
            CycleEvent(type = CycleEvent.Type.ISSUES_INGESTED, occurredAt = WINDOW_START.plusHours(2).millis),
        )
    }

    @Test
    fun `a WSP cycle's ingestion names its audit and violation count`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()

        val events = CycleActivityBuilder.build(
            input(
                program = PricingProgram.WSP_ENFORCEMENT,
                wspAuditToken = auditToken,
                wspIssueCount = 3L,
                firstIngestion = WINDOW_START,
                ingestionRuns = listOf(CycleActivityInput.IngestionRun(ingestedAt = WINDOW_START, issueCount = 9)),
            ),
        )

        assertThat(events.filter { it.type == CycleEvent.Type.ISSUES_INGESTED }).containsExactly(
            CycleEvent(
                type = CycleEvent.Type.ISSUES_INGESTED,
                occurredAt = WINDOW_START.millis,
                detail = "Pricing audit ${auditToken.id} ready with 3 violations",
            ),
        )
    }

    @Test
    fun `adds a submitted event per appeal and a decided event once an appeal is decided`() {
        val pending = appeal(CycleAppealKind.MSRP, CycleAppealStatus.PENDING, submittedAt = WINDOW_START.plusDays(2))
        val approved = appeal(
            CycleAppealKind.WSP,
            CycleAppealStatus.APPROVED,
            submittedAt = WINDOW_START.plusDays(1),
            decidedAt = WINDOW_START.plusDays(3),
        )

        val events = CycleActivityBuilder.build(input(appeals = listOf(pending, approved)))

        assertThat(events.drop(1)).containsExactly(
            CycleEvent(
                type = CycleEvent.Type.APPEAL_SUBMITTED,
                occurredAt = WINDOW_START.plusDays(1).millis,
                detail = "4 violations",
            ),
            CycleEvent(
                type = CycleEvent.Type.APPEAL_SUBMITTED,
                occurredAt = WINDOW_START.plusDays(2).millis,
                detail = "4 product options",
            ),
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = WINDOW_START.plusDays(3).millis,
                actorName = "Ada Admin",
                detail = "4 violations · after 2 days",
                appealStatus = CycleAppealProto.Status.APPROVED,
            ),
        )
    }

    @Test
    fun `formats decided appeal wait durations by UTC calendar days and carries the appeal status`() {
        val sameDayDecidedAt = DateTime(2026, 6, 2, 15, 18, DateTimeZone.UTC)
        val sameDay = appeal(
            kind = CycleAppealKind.MSRP,
            status = CycleAppealStatus.APPROVED,
            submittedAt = DateTime(2026, 6, 2, 11, 40, DateTimeZone.UTC),
            decidedAt = sameDayDecidedAt,
            itemCount = 2,
        )
        val nextDayDecidedAt = DateTime(2026, 6, 4, 8, 0, DateTimeZone.UTC)
        val nextDayAcrossMidnight = appeal(
            kind = CycleAppealKind.WSP,
            status = CycleAppealStatus.REJECTED,
            submittedAt = DateTime(2026, 6, 3, 22, 0, DateTimeZone.UTC),
            decidedAt = nextDayDecidedAt,
            itemCount = 1,
        )
        val longWaitDecidedAt = DateTime(2026, 11, 20, 14, 22, DateTimeZone.UTC)
        val longWait = appeal(
            kind = CycleAppealKind.MSRP,
            status = CycleAppealStatus.REJECTED,
            submittedAt = DateTime(2026, 9, 29, 16, 5, DateTimeZone.UTC),
            decidedAt = longWaitDecidedAt,
            itemCount = 3,
        )
        val singleMsrp = appeal(
            kind = CycleAppealKind.MSRP,
            status = CycleAppealStatus.PENDING,
            submittedAt = DateTime(2026, 6, 5, 9, 0, DateTimeZone.UTC),
            itemCount = 1,
        )

        val events = CycleActivityBuilder.build(
            input(appeals = listOf(sameDay, nextDayAcrossMidnight, longWait, singleMsrp)),
        )

        assertThat(events.filter { it.type == CycleEvent.Type.APPEAL_SUBMITTED }.map { it.detail to it.appealStatus })
            .containsExactly(
                "2 product options" to null,
                "1 violation" to null,
                "1 product option" to null,
                "3 product options" to null,
            )
        assertThat(events.filter { it.type == CycleEvent.Type.APPEAL_DECIDED }).containsExactly(
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = sameDayDecidedAt.millis,
                actorName = "Ada Admin",
                detail = "2 product options · same day",
                appealStatus = CycleAppealProto.Status.APPROVED,
            ),
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = nextDayDecidedAt.millis,
                actorName = "Ada Admin",
                detail = "1 violation · after 1 day",
                appealStatus = CycleAppealProto.Status.REJECTED,
            ),
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = longWaitDecidedAt.millis,
                actorName = "Ada Admin",
                detail = "3 product options · after 52 days",
                appealStatus = CycleAppealProto.Status.REJECTED,
            ),
        )
    }

    @Test
    fun `converts non-UTC appeal timestamps to UTC calendar days before computing wait duration`() {
        val offsetZone = DateTimeZone.forOffsetHours(-8)
        val sameUtcDayDecidedAt = DateTime(2026, 7, 2, 10, 0, offsetZone)
        val differentLocalSameUtcDay = appeal(
            kind = CycleAppealKind.MSRP,
            status = CycleAppealStatus.APPROVED,
            submittedAt = DateTime(2026, 7, 1, 17, 0, offsetZone),
            decidedAt = sameUtcDayDecidedAt,
            itemCount = 2,
        )
        val acrossUtcMidnightDecidedAt = DateTime(2026, 7, 5, 16, 30, offsetZone)
        val sameLocalDifferentUtcDay = appeal(
            kind = CycleAppealKind.WSP,
            status = CycleAppealStatus.REJECTED,
            submittedAt = DateTime(2026, 7, 5, 15, 30, offsetZone),
            decidedAt = acrossUtcMidnightDecidedAt,
            itemCount = 1,
        )

        val events = CycleActivityBuilder.build(
            input(appeals = listOf(differentLocalSameUtcDay, sameLocalDifferentUtcDay)),
        )

        assertThat(events.filter { it.type == CycleEvent.Type.APPEAL_DECIDED }).containsExactly(
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = sameUtcDayDecidedAt.millis,
                actorName = "Ada Admin",
                detail = "2 product options · same day",
                appealStatus = CycleAppealProto.Status.APPROVED,
            ),
            CycleEvent(
                type = CycleEvent.Type.APPEAL_DECIDED,
                occurredAt = acrossUtcMidnightDecidedAt.millis,
                actorName = "Ada Admin",
                detail = "1 violation · after 1 day",
                appealStatus = CycleAppealProto.Status.REJECTED,
            ),
        )
    }

    private fun appeal(
        kind: CycleAppealKind,
        status: CycleAppealStatus,
        submittedAt: DateTime,
        decidedAt: DateTime? = null,
        itemCount: Int = 4,
    ): CycleAppeal = CycleAppeal(
        appealToken = "appeal_${submittedAt.millis}",
        kind = kind,
        cycleToken = null,
        status = status,
        submittedAt = submittedAt,
        decidedAt = decidedAt,
        decidedByName = decidedAt?.let { "Ada Admin" },
        itemCount = itemCount,
        acceptedCount = null,
    )

    private fun input(
        program: PricingProgram = PricingProgram.MSRP_ENFORCEMENT,
        windowEnd: DateTime? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        wspAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null,
        wspIssueCount: Long = 0L,
        firstIngestion: DateTime? = null,
        ingestionRuns: List<CycleActivityInput.IngestionRun> = listOf(),
        originalDeadlineAt: DateTime? = null,
        deadlineChanges: List<DeadlineChange> = listOf(),
        outreachEmailSentAts: List<DateTime> = listOf(),
        reminderEmailSentAts: List<DateTime> = listOf(),
        appeals: List<CycleAppeal> = listOf(),
    ): CycleActivityInput = CycleActivityInput(
        program = program,
        windowStart = WINDOW_START,
        windowEnd = windowEnd,
        closeReason = closeReason,
        wspAuditToken = wspAuditToken,
        wspIssueCount = wspIssueCount,
        firstIngestion = firstIngestion,
        ingestionRuns = ingestionRuns,
        originalDeadlineAt = originalDeadlineAt,
        deadlineChangesOldestFirst = deadlineChanges,
        outreachEmailSentAts = outreachEmailSentAts,
        reminderEmailSentAts = reminderEmailSentAts,
        appeals = appeals,
    )
}
