package com.faire.catalogs.pricing_parity.enforcement.service

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries.EgregiousPendingStampRow
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.common.mapToSet
import org.joda.time.DateTime

internal data class MsrpEnforcementDeadline(
    val deadlineAt: DateTime,
    val source: MsrpEnforcementDeadlineSource,
    val openCycleWindowStart: DateTime?,
)

internal enum class MsrpEnforcementDeadlineSource {
    STORED,
    DERIVED,
}

internal data class MsrpEnforcementIssueDeadlines(
    private val openEnforcementCycle: BrandPricingIssueCycle?,
    private val resolutionDeadlineDays: Int,
) {
    fun deadlineOf(readyForActionsAt: DateTime?): DateTime? {
        if (readyForActionsAt == null) return null
        val ownDeadline = readyForActionsAt.plusDays(resolutionDeadlineDays)
        val storedDeadline = openEnforcementCycle?.storedDeadlineFor(readyForActionsAt) ?: return ownDeadline
        return maxOf(ownDeadline, storedDeadline)
    }

    fun isNotPastDeadline(readyForActionsAt: DateTime?, now: DateTime): Boolean =
        deadlineOf(readyForActionsAt)?.isAfter(now) ?: true

    fun earliestUpcomingDeadline(readyForActionsAts: Collection<DateTime?>, now: DateTime): DateTime? =
        readyForActionsAts.mapNotNull(::deadlineOf).filter { it.isAfter(now) }.minOrNull()

    fun latestPassedDeadline(readyForActionsAts: Collection<DateTime?>, now: DateTime): DateTime? =
        readyForActionsAts.mapNotNull(::deadlineOf).filterNot { it.isAfter(now) }.maxOrNull()

    /**
     * Distinct products with a row before its deadline (unstamped rows included) and with a row past it. A product
     * with rows on both sides counts in both.
     */
    fun productCountsByDeadline(rows: Collection<EgregiousPendingStampRow>, now: DateTime): ProductCountsByDeadline {
        val rowsByDeadline = rowsByDeadline(rows, now)
        return ProductCountsByDeadline(
            preDeadlineProductCount = rowsByDeadline.preDeadline.mapToSet { it.productToken }.size.toLong(),
            postDeadlineProductCount = rowsByDeadline.postDeadline.mapToSet { it.productToken }.size.toLong(),
        )
    }

    /**
     * Distinct options with a row before its deadline (unstamped rows included) and with a row past it. An option
     * with rows on both sides counts in both.
     */
    fun optionCountsByDeadline(rows: Collection<EgregiousPendingStampRow>, now: DateTime): OptionCountsByDeadline {
        val rowsByDeadline = rowsByDeadline(rows, now)
        return OptionCountsByDeadline(
            preDeadlineOptionCount = rowsByDeadline.preDeadline.mapToSet { it.productOptionToken }.size.toLong(),
            postDeadlineOptionCount = rowsByDeadline.postDeadline.mapToSet { it.productOptionToken }.size.toLong(),
        )
    }

    fun issueScope(capturedAtCutoff: DateTime): MsrpEnforcementIssueScope = MsrpEnforcementIssueScope(
        capturedAtCutoff = capturedAtCutoff,
        openCycleWindowStart = openEnforcementCycle?.takeIf { it.actionDeadlineAt != null }?.windowStart,
    )

    private fun rowsByDeadline(rows: Collection<EgregiousPendingStampRow>, now: DateTime): RowsByDeadline {
        val (preDeadline, postDeadline) = rows.partition { isNotPastDeadline(it.readyForActionsAt, now) }
        return RowsByDeadline(preDeadline = preDeadline, postDeadline = postDeadline)
    }

    private data class RowsByDeadline(
        val preDeadline: List<EgregiousPendingStampRow>,
        val postDeadline: List<EgregiousPendingStampRow>,
    )
}

internal data class ProductCountsByDeadline(
    val preDeadlineProductCount: Long,
    val postDeadlineProductCount: Long,
)

internal data class OptionCountsByDeadline(
    val preDeadlineOptionCount: Long,
    val postDeadlineOptionCount: Long,
)

private fun BrandPricingIssueCycle.storedDeadlineFor(readyForActionsAt: DateTime): DateTime? =
    actionDeadlineAt?.takeUnless { readyForActionsAt.isBefore(windowStart) }
