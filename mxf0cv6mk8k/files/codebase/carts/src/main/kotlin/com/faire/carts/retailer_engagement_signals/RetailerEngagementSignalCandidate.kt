package com.faire.carts.retailer_engagement_signals

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import org.joda.time.DateTime

/**
 * One row from the `retailer_engagement_signals` Dynamo table. [entityToken] is a product token when
 * [actionType] is [RetailerEngagementActionType.PRODUCT_VIEW], and a brand token for
 * [RetailerEngagementActionType.BRAND_VIEW]/[RetailerEngagementActionType.BRAND_SEARCH].
 */
internal data class RetailerEngagementSignalCandidate(
    val retailerToken: Token<RETAILER>,
    val actionType: RetailerEngagementActionType,
    val entityToken: String,
    val isRepeatInteraction: Boolean,
    val interactionCount: Long,
    val lastOccurredAt: DateTime,
    val brandToken: Token<BRAND>,
    val cartToken: Token<CART>,
)
