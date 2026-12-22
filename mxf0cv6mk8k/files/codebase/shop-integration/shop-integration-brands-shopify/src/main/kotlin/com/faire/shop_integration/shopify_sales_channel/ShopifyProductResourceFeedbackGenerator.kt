package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

/**
 * This interface is used to generate feedback messages for a given product, which will be sent to Shopify.
 *
 * @see PostShopifyProductResourceFeedbackJobHandler for more details on how this is used.
 */
internal interface ShopifyProductResourceFeedbackGenerator {
    /**
     * Generates feedback messages for a given product.
     * Implementations must return a list of strings, the list can be empty.
     * Thrown exceptions will be caught and logged as errors.
     */
    fun generate(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): List<String>
}
