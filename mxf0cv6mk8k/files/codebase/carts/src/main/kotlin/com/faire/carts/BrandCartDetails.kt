package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import org.joda.time.DateTime

internal data class BrandCartDetails(
    val brandCartToken: Token<BRAND_CART>,
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val containsSale: Boolean,
    val hasActiveTieredPromo: Boolean = false,
    val hasOpenEndedPromo: Boolean = false,
    val earliestPromoEndAt: DateTime? = null,
    val latestPromoEndAt: DateTime? = null,
    val latestPromoStartAt: DateTime? = null,
    val lastComputedAt: DateTime,
)
