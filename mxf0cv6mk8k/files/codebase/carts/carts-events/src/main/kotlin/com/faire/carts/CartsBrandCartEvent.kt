package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.carts.BrandCart
import org.joda.time.DateTime

/**
 * Event for backend to replicate brand_carts back from carts service
 * The current `BrandCartEvent` will be deprecated when carts service becomes the source of truth for `brand_carts`,
 * and the columns in `brand_carts` that aren't needed by backend will be dropped
 */
@EventStreamName("carts_brand_carts")
data class CartsBrandCartEvent(
    override val token: Token<BRAND_CART>,
    override val version: Long,
    val brandToken: Token<BRAND>,
    val cartToken: Token<CART>,
    val retailerToken: Token<RETAILER>?,
    val state: BrandCart.State,
    val hasPositiveQuantityItem: Boolean?,
    val lastItemAddedAt: DateTime?,
    val lastUpdatedByRetailerAt: DateTime,
    val itemCount: Long?,

    val createdAt: DateTime? = null,

    // TODO(oren k): The fields below are only needed until migration is complete, to allow for safe rollback.
    val checkedOutAt: DateTime?,
    val requestedShipDate: DateTime?,
    val eligibleForInsider: Boolean?,
    val nudgeShowTime: DateTime?,
) : VersionedEntityEvent, ExposedEntityEvent<BRAND_CART> {
    override fun shardingKey(): String = token.id
}
