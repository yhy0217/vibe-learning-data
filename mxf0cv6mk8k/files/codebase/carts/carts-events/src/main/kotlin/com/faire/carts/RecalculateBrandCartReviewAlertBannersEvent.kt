package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName

@EventStreamName("recalculate-brand-cart-review-alert-banners")
data class RecalculateBrandCartReviewAlertBannersEvent(
    // the retailer whose user's brand cart review alert banners need to be recalculated
    val retailerToken: Token<RETAILER>,
    @Deprecated("Use brandTokensByUserToken instead")
    val affectedCartToken: Token<CART>? = null,
    @Deprecated("Use brandTokensByUserToken instead")
    val affectedBrandTokens: Set<Token<BRAND>> = setOf(),
    @Deprecated("Use brandTokensByUserToken instead")
    val affectedBrandCartTokens: Collection<Token<BRAND_CART>> = setOf(),
    val affectedUserTokens: Set<Token<USER>>,
    // Contains a mapping of user to set of other users who have requested a review from them
    val requestedByUserTokensByUserToken: Map<Token<USER>, Collection<Token<USER>>>,
    // Contains a mapping of user to set of brands (of whose cart) the user has been requested to review
    val brandTokensByUserToken: Map<Token<USER>, Collection<Token<BRAND>>>,
) : Event {
    override fun shardingKey(): String = retailerToken.id
}
