package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.WebBridgeImportJobItemQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the web bridge import job token for an indexed product.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class IndexedProductWebBridgeCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): WebBridgeIndexableUpdateProduct {
        val webBridgeImportJobToken = WebBridgeImportJobItemQueries
            .findImportJobTokenByProductToken(session, dbProduct.token)?.id

        return WebBridgeIndexableUpdateProduct(
            token = dbProduct.token.id,
            webBridgeImportJobToken = webBridgeImportJobToken,
        )
    }
}

/**
 * Represents the web bridge import job data of an indexed product.
 */
internal data class WebBridgeIndexableUpdateProduct(
    override val token: String,
    val webBridgeImportJobToken: String?,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::webBridgeImportJobToken.name to webBridgeImportJobToken,
    )
}
