package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob

internal data class ResyncBrandOrderFulfillmentTagJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
    val brandToken: Token<BRAND>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    val lockName: String
        get() = "${javaClass.simpleName}::$brandOrderMatchId"
}
