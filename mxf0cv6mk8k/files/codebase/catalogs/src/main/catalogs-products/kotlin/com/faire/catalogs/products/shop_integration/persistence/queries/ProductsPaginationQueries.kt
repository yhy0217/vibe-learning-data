package com.faire.catalogs.products.shop_integration.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.internal.service.BrandProductStablePagination
import com.faire.catalogs.products.shop_integration.service.CatalogsBrandProductStablePagination
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.pagination.UpdatedAtStablePagination
import com.faire.proto.data.Product
import datadog.trace.api.Trace
import org.joda.time.DateTime

@TagProductArea(ProductArea.FAIRESYNC)
internal object ProductsPaginationQueries {
    @Trace
    fun getProductsForBrandByUpdatedAtWithStablePagination(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        updatedAtMin: DateTime,
        updatedAtMinId: Id<DbCatalogProduct>?,
        sku: String?,
        includeDeleted: Boolean,
        productTokens: Set<Token<PRODUCT>> = setOf(),
    ): UpdatedAtStablePagination.QueryResultWithPaginationCursor<
        DbCatalogProduct,
        BrandProductStablePagination.Cursor<DbCatalogProduct>,
        > {
        val results = buildUpdatedAtStablePaginationQuery(
            session = session,
            brandToken = brandToken,
            limit = limit,
            updatedAtMin = updatedAtMin,
            updatedAtMinId = updatedAtMinId,
            sku = sku,
            includeDeleted = includeDeleted,
            productTokens = productTokens,
        )

        val nextPageCursor = getNextPageCursor(
            results = results,
            limit = limit,
            cursorConstructor = { nextPageUpdatedAtMin: DateTime, nextPageUpdatedAtMinId: Id<DbCatalogProduct> ->
                CatalogsBrandProductStablePagination.UpdatedAtCursor(
                    updatedAtMin = nextPageUpdatedAtMin,
                    updatedAtMinId = nextPageUpdatedAtMinId,
                    queryParams = BrandProductStablePagination.QueryParams(
                        limit = limit,
                        sku = sku,
                        productTokens = productTokens,
                        includeDeleted = includeDeleted,
                    ),
                )
            },
        )

        return UpdatedAtStablePagination.QueryResultWithPaginationCursor(results, nextPageCursor)
    }

    // This can not leverage SQLDelight because of custom query creation logic. This _could_ be adjusted to leverage
    // structured query logic if `IGNORE INDEX` is supported in the future.
    @Suppress("DO_NOT_USE_NATIVE_QUERIES")
    private fun buildUpdatedAtStablePaginationQuery(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        updatedAtMin: DateTime,
        updatedAtMinId: Id<DbCatalogProduct>?,
        sku: String?,
        includeDeleted: Boolean,
        productTokens: Set<Token<PRODUCT>> = setOf(),
    ): List<DbCatalogProduct> {
        val sqlQuery = buildString {
            append(
                """
        SELECT p.*
        FROM products p
                """.trimIndent(),
            )
            if (sku != null) {
                append("\nINNER JOIN product_options po ON po.product_token = p.token")
            }
            append("\nWHERE p.brand_token = :brandToken\n")
            if (!includeDeleted) {
                append("AND p.lifecycle_state != '${Product.LifecycleState.SOFT_DELETED.name}'\n")
            }

            if (updatedAtMinId != null) {
                append("AND (p.updated_at, p.id) > (:updatedAt, :updatedAtMinId)\n")
            } else {
                append("AND p.updated_at >= :updatedAt\n")
            }

            if (sku != null) {
                append("AND po.brand_code = :brandCode\n")
            }
            if (productTokens.isNotEmpty()) {
                append("AND p.token IN :productTokens\n")
            }
            append("ORDER BY p.updated_at ASC, p.id ASC\n")
            append("LIMIT :limit")
        }

        val query = session.hibernateSession().createNativeQuery(sqlQuery, DbCatalogProduct::class.java)
        query.setParameter("brandToken", brandToken.id)
        query.setParameter("updatedAt", updatedAtMin)
        if (sku != null) {
            query.setParameter("brandCode", sku)
        }
        if (productTokens.isNotEmpty()) {
            query.setParameter("productTokens", productTokens.mapToSet { it.toString() })
        }
        if (updatedAtMinId != null) {
            query.setParameter("updatedAtMinId", updatedAtMinId)
        }
        query.setParameter("limit", limit)

        @Suppress("UNCHECKED_CAST")
        return query.resultList as List<DbCatalogProduct>
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun getNextPageCursor(
        results: List<DbCatalogProduct>,
        limit: Int,
        cursorConstructor: (
            nextPageUpdatedAtMin: DateTime,
            nextPageUpdatedAtMinId: Id<DbCatalogProduct>,
        ) -> BrandProductStablePagination.Cursor<DbCatalogProduct>,
    ): BrandProductStablePagination.Cursor<DbCatalogProduct>? {
        if (results.size < limit) {
            return null
        }

        val maxUpdatedAt = results.maxOf { it.updatedAt }
        val maxUpdatedAtId = results.filter { it.updatedAt == maxUpdatedAt }.maxOf { it.id }

        return cursorConstructor(maxUpdatedAt, maxUpdatedAtId)
    }
}
