package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.proto.data.FaireMoney
import kotlin.math.ceil

/**
 * Converts an MSRP review's observed case price into a per-unit price, since reference and Faire
 * retail prices are per-unit while the reviewed price covers the whole observed case.
 */
internal object MsrpReviewUnitPriceCalculator {
    fun toUnitPrice(price: FaireMoney?, caseSize: Long?): FaireMoney? {
        if (price == null) return null
        val effectiveCaseSize = caseSize?.takeIf { it > 1 } ?: return price
        val amountCents = price.amountCents ?: return price
        return price.copy(amountCents = ceil(amountCents.toDouble() / effectiveCaseSize).toLong())
    }
}
