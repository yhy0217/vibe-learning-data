package com.faire.search.searchers

import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.search.ProductsCatNavClient
import com.faire.search.ProductsInCategorySearcher
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductsInCategorySearcher @Inject constructor(
    private val productsCatNavClient: ProductsCatNavClient,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
) : ProductsInCategorySearcher {
    override fun getEcoFriendlyProductsInCategoryPathIdentifier(
        categoryPathIdentifier: String,
        maxResults: Long,
    ): List<Token<PRODUCT>> {
        return productsCatNavClient.search(
            categoryPathIdentifier = categoryPathIdentifier,
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = maxResults,
            ),
            filterKeys = listOf(
                supportedCatNavFilterKeyFactory.withNavigationPath(
                    "$categoryPathIdentifier|$ECO_FRIENDLY_PRODUCTS",
                ),
            ),
        ).productTokens
    }
}
