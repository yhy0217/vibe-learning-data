package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.syncjobs.jobs.TokenContextJob

internal data class RemoveFaireSalesChannelsForShopifyProductsJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val faireBrandToken: Token<BRAND>,
    val isScheduledSalesChannelRemoval: Boolean = false,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken: Token<RETAILER_POS_LINK> = posLinkToken
}
