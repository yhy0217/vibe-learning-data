package com.faire.catalogs.web_bridge.persistence.queries

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object WebBridgeSkippedProductQueries {
    fun findByIdOrNull(
        session: ReadSession,
        skippedProductId: String,
    ): DbCatalogWebBridgeSkippedProduct? {
        val id: Id<DbCatalogWebBridgeSkippedProduct> = Id.of(skippedProductId)
        return session.get(DbCatalogWebBridgeSkippedProduct::class.java, id)
    }

    fun findPageOptionTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Set<String> {
        val entities = session.createYawnCriteria(DbCatalogWebBridgeSkippedProductTable) { skippedProduct ->
            addEq(skippedProduct.brandToken, brandToken)
        }.list()
        return entities.mapTo(mutableSetOf()) { it.pageOptionToken }
    }
}
