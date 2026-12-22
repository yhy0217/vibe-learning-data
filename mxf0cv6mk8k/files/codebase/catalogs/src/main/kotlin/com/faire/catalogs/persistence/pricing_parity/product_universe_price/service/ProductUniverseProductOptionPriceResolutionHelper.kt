package com.faire.catalogs.persistence.pricing_parity.product_universe_price.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper that evaluates whether a PENDING universe product option price should be resolved
 * based on an updated product option price.
 *
 * Resolution is direction-aware:
 * - [ProductUniverseProductOptionPriceIssueType.OVERPRICED] resolves once the retail price is
 *   no more than [TOLERANCE_PERCENT] above the reference MSRP.
 * - [ProductUniverseProductOptionPriceIssueType.UNDERPRICED] resolves once the retail price is
 *   within [TOLERANCE_PERCENT] above or below the reference MSRP.
 *
 * Both prices must be non-negative and in the same currency. When the reference MSRP is zero,
 * resolution requires an exact match (retail price must also be zero).
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
class ProductUniverseProductOptionPriceResolutionHelper @Inject constructor() {

    /**
     * Returns true if [retailPriceCents] is within [TOLERANCE_PERCENT] of [referenceMsrpCents] on
     * the range implied by [issueType]: overpriced rows resolve once the retail price drops to
     * no more than the tolerance above the reference; underpriced rows resolve once the retail
     * price is within the tolerance above or below the reference.
     *
     * When [referenceMsrpCents] is zero, returns true only if [retailPriceCents] is also zero.
     */
    fun isResolved(
        retailPriceCents: Long,
        referenceMsrpCents: Long,
        issueType: ProductUniverseProductOptionPriceIssueType,
    ): Boolean {
        if (referenceMsrpCents == 0L) {
            return retailPriceCents == 0L
        }
        val diff = retailPriceCents - referenceMsrpCents
        val ratio = diff.toDouble() / referenceMsrpCents.toDouble()
        return when (issueType) {
            ProductUniverseProductOptionPriceIssueType.UNDERPRICED ->
                ratio in -TOLERANCE_PERCENT..TOLERANCE_PERCENT
            ProductUniverseProductOptionPriceIssueType.OVERPRICED -> ratio <= TOLERANCE_PERCENT
        }
    }

    fun isResolved(
        retailPrice: FaireMoney?,
        referenceMsrp: FaireMoney,
        issueType: ProductUniverseProductOptionPriceIssueType,
    ): Boolean {
        val retailPriceCents = retailPrice?.amountCents ?: return true
        val referenceMsrpCents = referenceMsrp.amountCents ?: return true
        if (retailPrice.currency != referenceMsrp.currency) return false
        return isResolved(retailPriceCents, referenceMsrpCents, issueType)
    }

    companion object {
        const val TOLERANCE_PERCENT = 0.05
    }
}
