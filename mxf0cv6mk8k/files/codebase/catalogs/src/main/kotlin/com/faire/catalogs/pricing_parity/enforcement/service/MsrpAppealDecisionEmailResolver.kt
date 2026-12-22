package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

/**
 * Derives the appeal-scoped [restorationExpected] flag of the MSRP appeal-accepted email from the decided
 * appeals and their linked product-option price rows, so the email only promises restored search
 * visibility when the appeal actually covered products that were downranked while it was under review.
 *
 * By the time the email sends, SubmitMsrpAppealJobHandler has already transitioned an APPROVED
 * appeal's rows to `REJECTED` (dismissed, so any downranking is being undone), so restoration is derived
 * from the appeal's submission timing rather than the now-terminal status.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpAppealDecisionEmailResolver {

    /** A decided appeal paired with its linked product-option price rows. */
    data class DecidedAppeal(
        val decision: CatalogMsrpAppealDecision,
        val submittedAt: DateTime,
        val priceRows: List<AppealPriceRow>,
    )

    /** The subset of a price row's fields the appeal-accepted email depends on. */
    data class AppealPriceRow(
        val isEgregious: Boolean,
        val deadline: DateTime?,
    )

    /**
     * True when at least one APPROVED appeal covered an egregious product that was downranked during
     * review — i.e. the appeal was submitted after the row's deadline, matching the appeal-timing rule in
     * [MsrpDownrankEligibilityResolver]. Drives the "your visibility will be restored" copy variant.
     */
    fun restorationExpected(appeals: List<DecidedAppeal>): Boolean {
        return appeals
            .filter { it.decision == CatalogMsrpAppealDecision.APPROVED }
            .any { appeal ->
                appeal.priceRows.any { row ->
                    row.isEgregious && wasDownrankedDuringReview(row.deadline, appeal.submittedAt)
                }
            }
    }

    private fun wasDownrankedDuringReview(deadline: DateTime?, appealSubmittedAt: DateTime): Boolean {
        return deadline != null && appealSubmittedAt.isAfter(deadline)
    }
}
