package com.faire.catalogs.persistence.pricing_parity.product_universe_price.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

/**
 * Decides whether a mispricing issue whose retail price has stopped conforming should be re-opened
 * for enforcement. The counterpart to [MsrpDownrankEligibilityResolver], which decides what happens
 * once the same deadline has passed.
 *
 * Only [ProductUniverseProductOptionPriceStatus.RESOLVED] rows qualify.
 * [ProductUniverseProductOptionPriceStatus.REJECTED] is the outcome where the brand's position was
 * upheld, and a later price move must not quietly undo it.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
object MsrpReopenEligibilityResolver {
    /**
     * A row with no [deadline] was never surfaced to the brand, so there is no window to be inside of
     * and it does not re-open.
     */
    fun isEligibleForReopen(
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean?,
        deadline: DateTime?,
        now: DateTime,
    ): Boolean {
        if (status != ProductUniverseProductOptionPriceStatus.RESOLVED) return false
        if (isEgregious != true) return false
        if (deadline == null) return false
        return now.isBefore(deadline)
    }
}
