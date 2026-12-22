package com.faire.catalogs.pricing_parity.brand_penalty.restore.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT

/**
 * Finds a brand's product-level violations that must be cleared before support can restore its standing.
 */
internal interface OutstandingViolationChecker {
    fun findOutstanding(brandToken: Token<BRAND>): List<OutstandingViolation>
}

internal data class OutstandingViolation(
    val type: OutstandingViolationType,
    val productToken: Token<PRODUCT>,
)

internal enum class OutstandingViolationType {
    MSRP_PRODUCT_DOWNRANK,
    WSP_PRODUCT_DELISTING,
}
