package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * Published for brand orders that have been synced to Shopify and cancelled on Faire.
 */
internal data class CancelSingleBrandOrderOnShopifyJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val matchId: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>
