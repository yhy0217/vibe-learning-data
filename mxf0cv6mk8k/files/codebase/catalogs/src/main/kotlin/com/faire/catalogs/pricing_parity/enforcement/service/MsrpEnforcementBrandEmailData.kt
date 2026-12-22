package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal data class MsrpEnforcementBrandEmailData(
    val brandToken: Token<BRAND>,
    val egregiousPendingIssuesCount: Long,
    val nonEgregiousPendingIssuesCount: Long,
    val resolutionDueAt: Long,
    val source: ProductUniverseProductOptionPriceSource,
    /**
     * Subset of [egregiousPendingIssuesCount] that the brand had already fixed before the price moved
     * back out of conformance. Only the pre-deadline reminder reads this; the other senders sharing
     * this payload leave it at zero.
     */
    val reopenedIssuesCount: Long = 0L,
)
