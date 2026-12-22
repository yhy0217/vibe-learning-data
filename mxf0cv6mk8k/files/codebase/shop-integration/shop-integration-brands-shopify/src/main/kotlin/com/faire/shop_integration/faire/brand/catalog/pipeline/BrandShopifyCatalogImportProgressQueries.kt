package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object BrandShopifyCatalogImportProgressQueries {
    fun singleOrNullByImportToken(
        session: ReadSession,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ): DbBrandShopifyCatalogImportProgress? {
        return session.createYawnCriteria(DbBrandShopifyCatalogImportProgressTable) { progress ->
            addEq(progress.brandCatalogImportToken, importToken)
        }.uniqueResult()
    }
}
