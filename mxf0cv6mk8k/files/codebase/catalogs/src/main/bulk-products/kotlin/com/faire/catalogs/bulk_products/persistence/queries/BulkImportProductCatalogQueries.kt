package com.faire.catalogs.bulk_products.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection

private const val PRODUCT_TOKEN_BATCH_SIZE = 1_000

internal object BulkImportProductCatalogQueries {
    fun findNamesAndLifecycleStates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<String, ProductTokenNameAndLifecycle> {
        return productTokens.chunked(PRODUCT_TOKEN_BATCH_SIZE).flatMap { batch ->
            session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                addIn(products.token, batch)
                addEq(products.brandToken, brandToken)
                project(
                    BulkImportProductCatalogQueries_ProductTokenNameAndLifecycleProjection.create(
                        token = products.token,
                        name = products.name,
                        lifecycleState = products.states.lifecycleState,
                    ),
                )
            }.list()
        }.associateBy { product -> product.token.id }
    }

    fun findProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): List<DbCatalogProduct> {
        if (productTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, productTokens)
            addEq(products.brandToken, brandToken)
        }.list()
    }

    fun findProductsWithName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String,
        preorder: Boolean?,
    ): List<ProductCreateIdentity> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.name, name)
            isNotDeleted(products)
            if (preorder != null) {
                addEq(products.orderability.isPreorderable, preorder)
            }
            project(BulkImportProductCatalogQueries_ProductCreateIdentityProjection.create(products.idempotenceToken))
        }.list()
    }

    @YawnProjection
    internal data class ProductCreateIdentity(val idempotenceToken: String?)

    @YawnProjection
    internal data class ProductTokenNameAndLifecycle(
        val token: Token<PRODUCT>,
        val name: String,
        val lifecycleState: Product.LifecycleState,
    )
}
