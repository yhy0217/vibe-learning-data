package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

internal object BrandPosProductOptionImportLock {
    fun name(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>, posProductId: Id<DbPosProduct>): String {
        return "BrandPosProductOptionImport::$brandLinkToken::$posProductId"
    }
}
