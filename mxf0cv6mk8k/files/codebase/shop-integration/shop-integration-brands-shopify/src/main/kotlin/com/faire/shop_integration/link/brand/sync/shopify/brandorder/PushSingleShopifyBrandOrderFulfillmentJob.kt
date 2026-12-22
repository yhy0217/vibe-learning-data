package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * Published for shipped orders that have already been synced to Shopify
 */
internal data class PushSingleShopifyBrandOrderFulfillmentJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val matchId: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>
