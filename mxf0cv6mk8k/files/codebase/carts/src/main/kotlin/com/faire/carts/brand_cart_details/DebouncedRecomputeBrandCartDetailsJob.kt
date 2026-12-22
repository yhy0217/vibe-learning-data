package com.faire.carts.brand_cart_details

import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.SYSTEM_CART_UPDATE
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.MqJob

/**
 * Debounced version of [RetailerRecomputeBrandCartDetailsJob] / [SystemRecomputeBrandCartDetailsJob].
 *
 * This job is responsible for actually recomputing the brand cart details stored in [DbBrandCartDetails].
 */
internal data class DebouncedRecomputeBrandCartDetailsJob(
    val brandCartTokens: Set<Token<BRAND_CART>>,
    // TODO(james.oliver): remove default
    val origin: BrandCartDetailsRecomputeOrigin = SYSTEM_CART_UPDATE,
) : MqJob
