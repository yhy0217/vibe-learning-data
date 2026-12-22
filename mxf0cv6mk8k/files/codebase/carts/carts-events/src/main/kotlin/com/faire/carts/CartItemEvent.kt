package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime

/**
 * Event to replicate cart_items from carts service.
 */
@EventStreamName("cart_items")
data class CartItemEvent(
    override val token: Token<CART_ITEM>,
    override val version: Long,
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val retailerToken: Token<RETAILER>?,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantity: Long,
    val price: FaireMoney,
    val testerPrice: FaireMoney,
    val includesTester: Boolean,
    val checkedOutAt: DateTime?,
    val createdAt: DateTime? = null,
    val updatedAt: DateTime? = null,
    val savedForLater: Boolean = false,
    val addedToCartAt: DateTime? = null,
    val productCollectionToken: Token<PREPACK>? = null,
) : VersionedEntityEvent, ExposedEntityEvent<CART_ITEM> {
    override fun shardingKey(): String = cartToken.id
}
