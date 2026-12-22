package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART_COLLABORATION

@EventStreamName("add-collaborator-to-brand-carts")
@TagProductArea(CART_COLLABORATION)
data class AddCollaboratorToBrandCartsEvent(
    // The user who made this cart change
    val userToken: Token<USER>,
    // List of brand cart tokens of the affected brand carts
    val brandCartTokens: List<Token<BRAND_CART>> = listOf(),
) : Event {
    override fun shardingKey(): String = userToken.id
}
