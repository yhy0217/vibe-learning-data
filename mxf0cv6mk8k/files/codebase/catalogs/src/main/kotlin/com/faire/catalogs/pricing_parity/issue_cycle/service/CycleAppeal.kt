package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import org.joda.time.DateTime

internal enum class CycleAppealKind {
    MSRP,
    WSP,
}

internal enum class CycleAppealStatus {
    PENDING,
    APPROVED,
    REJECTED,
}

/**
 * One pricing appeal of a brand and the pricing issue cycle it belongs to. [cycleToken] is null when
 * the appeal matches no cycle.
 *
 * [itemCount] is every MSRP option in the appeal's feedback or the WSP audit's violations. MSRP
 * [acceptedCount] counts only options selected for review, so [acceptedCount] / [itemCount] is not the
 * ratio the appeal decision used. [acceptedCount] is set for MSRP appeals only.
 *
 * [decidedByName] is null while the appeal is pending or when the decider has no user row.
 *
 * Counts reflect the issues' current statuses, so they can change after the decision.
 */
internal data class CycleAppeal(
    val appealToken: String,
    val kind: CycleAppealKind,
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
    val status: CycleAppealStatus,
    val submittedAt: DateTime,
    val decidedAt: DateTime?,
    val decidedByName: String?,
    val itemCount: Int,
    val acceptedCount: Int?,
)

/** Every appeal of one brand linked to its cycles, newest first. */
internal data class BrandCycleAppeals(
    val appeals: List<CycleAppeal>,
) {
    val unlinkedAppeals: List<CycleAppeal>
        get() = appeals.filter { it.cycleToken == null }

    fun appealsFor(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): List<CycleAppeal> =
        appeals.filter { it.cycleToken == cycleToken }
}
