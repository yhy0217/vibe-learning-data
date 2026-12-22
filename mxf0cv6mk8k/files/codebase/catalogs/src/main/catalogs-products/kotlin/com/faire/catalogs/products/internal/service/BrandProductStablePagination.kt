package com.faire.catalogs.products.internal.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.pagination.StablePaginationCursor

/**
 * This code is using an object wrapper to workaround Kotlin compiler issues referencing the extension function
 */
internal object BrandProductStablePagination {
    /**
     * Narrow down the interface for function signatures
     */
    interface Cursor<TProduct : DbCatalogProduct> : StablePaginationCursor<TProduct> {
        override val queryParams: QueryParams
    }

    /**
     * Parameters provided for querying products.
     * @see [Cursor]
     */
    data class QueryParams(
        val limit: Int,
        val sku: String?,
        val productTokens: Set<Token<PRODUCT>>,
        val includeDeleted: Boolean,
    ) : StablePaginationCursor.QueryParams

    /**
     * Provides a service-specific serialization strategy for cursor instances.
     */
    interface CursorSerialization {
        fun serialize(cursor: Cursor<out DbCatalogProduct>): String
        fun deserialize(serialized: String): Cursor<out DbCatalogProduct>
    }
}
