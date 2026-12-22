package com.faire.catalogs.bulk_products.admin.product_csv.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.yawn.pagination.PageNumber

internal class PaginatedProductCatalogIterator constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val brandToken: Token<BRAND>,
    private val pageSize: Int,
) : Iterator<List<Product>> {
    private var numPagesLoaded: Int = 0
    private var nextPage: List<Product> = loadNextPage()

    override fun hasNext(): Boolean = nextPage.isNotEmpty()

    private fun loadNextPage(): List<Product> {
        val productTokens = transactor.callPrimaryReadOnly { session ->
            ProductQueries.getPaginatedProductTokensByBrandToken(
                session = session,
                brandToken = brandToken,
                includeDeleted = false,
                page = PageNumber.zeroIndexed(numPagesLoaded) / pageSize,
            )
        }
        val productsMap = wireCache.getProductsByTokens(productTokens)
        numPagesLoaded++
        return productTokens.map { productsMap.getValue(it) }
    }

    override fun next(): List<Product> {
        val page = nextPage
        nextPage = loadNextPage()
        return page
    }
}
