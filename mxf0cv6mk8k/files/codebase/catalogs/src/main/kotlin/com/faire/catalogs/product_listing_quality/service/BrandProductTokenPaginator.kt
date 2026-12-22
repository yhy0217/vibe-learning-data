package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PAGE_SIZE = 25

/**
 * Walks every product of a brand, one page at a time, so brand-wide listing quality clean-ups don't have to load a
 * whole catalog into memory.
 */
@Singleton
internal class BrandProductTokenPaginator @Inject constructor(
    private val transactor: Transactor,
) {
    /**
     * Invokes [action] once per product token of [brandToken], deleted products included: a suggestion applied
     * before a product was deleted still needs cleaning up.
     */
    fun forEachProductToken(brandToken: Token<BRAND>, action: (Token<PRODUCT>) -> Unit) {
        var pageNumber = PageNumber.starting()
        do {
            val productTokens = transactor.callReplicaReadOnly { session ->
                ProductQueries.getPaginatedProductTokensByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    includeDeleted = true,
                    page = pageNumber / PAGE_SIZE,
                )
            }

            for (productToken in productTokens) { action(productToken) }

            pageNumber = pageNumber.next()
        } while (productTokens.size >= PAGE_SIZE)
    }
}
