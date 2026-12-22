package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.FAIRE_SOURCE_CART_REVIEW
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@EventStreamName("faire-source-cart-review-requests")
@TagProductArea(ProductArea.FAIRE_SOURCE_CART_REVIEW)
data class FaireSourceCartReviewRequestEvent(
    val retailerToken: Token<RETAILER>,
    val cartToken: Token<CART>,
    val reviewToken: Token<FAIRE_SOURCE_CART_REVIEW>,
    val requesterFirstName: String,
    val requestedReviewerTokens: Set<Token<USER>>,
) : Event {
    override fun shardingKey(): String = reviewToken.id
}
