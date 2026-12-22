package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * A job to setup a brand link with a Shopify sales channel.
 */
internal data class ShopifySalesChannelBrandSetupJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val relink: Boolean = false,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>
