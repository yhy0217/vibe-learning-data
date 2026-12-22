package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.MqJob

internal data class UnlinkBrandShopifySalesChannelJob(
    val brandToken: Token<BRAND>,
    val brandLinkTokens: List<Token<RETAILER_POS_BRAND_LINK>>,
    val reason: Reason,
) : MqJob {
    enum class Reason {
        BRAND_REJECTED_FOR_FRAUD,
        BRAND_BLACKLISTED,
    }
}
