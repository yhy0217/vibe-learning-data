package com.faire.carts.brand_cart_details

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.MqJob

internal interface RecomputeBrandCartDetailsJob : MqJob {
    val brandCartTokens: Set<Token<BRAND_CART>>
    val origin: BrandCartDetailsRecomputeOrigin
}

/**
 * Retailer-initiated recompute job with a short (5s) debounce window.
 * Published when a retailer edits their cart.
 */
internal data class RetailerRecomputeBrandCartDetailsJob(
    override val brandCartTokens: Set<Token<BRAND_CART>>,
    override val origin: BrandCartDetailsRecomputeOrigin,
) : RecomputeBrandCartDetailsJob

/**
 * System-initiated recompute job with a longer (60s) debounce window.
 * Published for brand pricing changes, promotions, and other system triggers.
 */
internal data class SystemRecomputeBrandCartDetailsJob(
    override val brandCartTokens: Set<Token<BRAND_CART>>,
    override val origin: BrandCartDetailsRecomputeOrigin,
) : RecomputeBrandCartDetailsJob
