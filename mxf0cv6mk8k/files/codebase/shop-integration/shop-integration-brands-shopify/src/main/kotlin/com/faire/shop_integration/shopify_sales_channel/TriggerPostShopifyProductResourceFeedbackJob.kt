package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob

internal data class TriggerPostShopifyProductResourceFeedbackJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val posProductId: Id<DbPosProduct>,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken: Token<RETAILER_POS_LINK> = posLinkToken
}
