package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob

internal data class BrandPosProductOptionImportJob(
    val posProductId: Id<DbPosProduct>,
    val brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>,
    val targetFaireProductToken: Token<TokenType.PRODUCT>? = null,
) : TokenContextJob<TokenType.RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}
