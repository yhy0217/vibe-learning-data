package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppeal
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealKind
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.CycleEvent
import com.faire.proto.pricing_parity.admin.DeadlineChange
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.Days
import org.joda.time.format.ISODateTimeFormat

/** What a cycle's activity is built from, all of it read from stored data. */
internal data class CycleActivityInput(
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    val wspIssueCount: Long,
    val firstIngestion: DateTime?,
    val ingestionRuns: List<IngestionRun>,
    val originalDeadlineAt: DateTime?,
    val deadlineChangesOldestFirst: List<DeadlineChange>,
    val outreachEmailSentAts: List<DateTime>,
    val reminderEmailSentAts: List<DateTime>,
    val appeals: List<CycleAppeal>,
) {
    data class IngestionRun(val ingestedAt: DateTime, val issueCount: Int)
}

/**
 * Builds a cycle's activity, oldest first. The deadline counts as set when the first outreach email in the window
 * went out, since that send stamps it, or at the window start when the cycle opened with its issues already stamped.
 * Email sends outside the cycle's window are left out. Each appeal linked to the cycle adds a submitted event and, once
 * decided, a decided event.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object CycleActivityBuilder {
    private val dateFormatter = ISODateTimeFormat.date().withZone(DateTimeZone.UTC)

    fun build(input: CycleActivityInput): List<CycleEvent> {
        val outreachSentAts = input.outreachEmailSentAts.filter { input.isInWindow(it) }.sorted()
        val reminderSentAts = input.reminderEmailSentAts.filter { input.isInWindow(it) }.sorted()

        val events = buildList {
            add(event(CycleEvent.Type.CYCLE_OPENED, input.windowStart))
            addAll(ingestionEvents(input))
            input.originalDeadlineAt?.let { deadlineAt ->
                add(
                    event(
                        CycleEvent.Type.DEADLINE_SET,
                        outreachSentAts.firstOrNull() ?: input.windowStart,
                        detail = dateFormatter.print(deadlineAt),
                    ),
                )
            }
            addAll(
                input.deadlineChangesOldestFirst.map { change ->
                    CycleEvent(
                        type = CycleEvent.Type.DEADLINE_CHANGED,
                        occurredAt = change.createdAt,
                        actorUserToken = change.changedByUserToken,
                        actorName = change.changedByName,
                        detail = change.reason,
                    )
                },
            )
            addAll(outreachSentAts.map { event(CycleEvent.Type.OUTREACH_EMAIL_SENT, it) })
            addAll(reminderSentAts.map { event(CycleEvent.Type.REMINDER_EMAIL_SENT, it) })
            addAll(input.appeals.flatMap { appeal -> appealEvents(appeal) })
            input.windowEnd?.let { windowEnd ->
                add(event(CycleEvent.Type.CYCLE_CLOSED, windowEnd, detail = input.closeReason?.let { describe(it) }))
            }
        }
        return events.sortedWith(compareBy<CycleEvent> { it.occurredAt }.thenBy { it.type?.value })
    }

    private fun ingestionEvents(input: CycleActivityInput): List<CycleEvent> {
        if (input.program == PricingProgram.WSP_ENFORCEMENT) {
            val readyAt = input.firstIngestion ?: return listOf()
            val auditToken = input.wspAuditToken ?: return listOf()
            return listOf(
                event(
                    CycleEvent.Type.ISSUES_INGESTED,
                    readyAt,
                    detail = "Pricing audit ${auditToken.id} ready with ${input.wspIssueCount} violations",
                ),
            )
        }
        if (input.ingestionRuns.isNotEmpty()) {
            return input.ingestionRuns.map { run ->
                event(CycleEvent.Type.ISSUES_INGESTED, run.ingestedAt, detail = "${run.issueCount} issues ingested")
            }
        }
        return listOfNotNull(input.firstIngestion?.let { event(CycleEvent.Type.ISSUES_INGESTED, it) })
    }

    private fun appealEvents(appeal: CycleAppeal): List<CycleEvent> {
        val itemSummary = formatItemCount(appeal.itemCount, appeal.kind)
        val submitted = event(
            CycleEvent.Type.APPEAL_SUBMITTED,
            appeal.submittedAt,
            detail = itemSummary,
        )
        if (appeal.status == CycleAppealStatus.PENDING) {
            return listOf(submitted)
        }

        val decidedAt = appeal.decidedAt ?: return listOf(submitted)
        val decided = CycleEvent(
            type = CycleEvent.Type.APPEAL_DECIDED,
            occurredAt = decidedAt.millis,
            actorName = appeal.decidedByName,
            detail = "$itemSummary · ${formatWaitDuration(appeal.submittedAt, decidedAt)}",
            appealStatus = appeal.status.toAdminProto(),
        )
        return listOf(submitted, decided)
    }

    private fun formatItemCount(count: Int, kind: CycleAppealKind): String {
        val noun = when (kind) {
            CycleAppealKind.MSRP -> if (count == 1) "product option" else "product options"
            CycleAppealKind.WSP -> if (count == 1) "violation" else "violations"
        }
        return "$count $noun"
    }

    private fun formatWaitDuration(submittedAt: DateTime, decidedAt: DateTime): String {
        val days = Days.daysBetween(
            submittedAt.withZone(DateTimeZone.UTC).toLocalDate(),
            decidedAt.withZone(DateTimeZone.UTC).toLocalDate(),
        ).days
        return when {
            days <= 0 -> "same day"
            days == 1 -> "after 1 day"
            else -> "after $days days"
        }
    }

    private fun CycleActivityInput.isInWindow(at: DateTime): Boolean =
        !at.isBefore(windowStart) && (windowEnd == null || !at.isAfter(windowEnd))

    private fun event(type: CycleEvent.Type, occurredAt: DateTime, detail: String? = null): CycleEvent =
        CycleEvent(type = type, occurredAt = occurredAt.millis, detail = detail)

    private fun describe(closeReason: BrandPricingIssueCycleCloseReason): String =
        closeReason.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
