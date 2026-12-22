package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.layout.persistence.RetailerProductVisitQueries
import com.faire.persistence.ReadSession
import org.joda.time.DateTime

private const val MAX_PRODUCT_VISITS_TO_FETCH = 500L

internal fun ReadSession.recentlyViewedProductTokens(
    retailerToken: Token<RETAILER>,
    lookBackStartAt: DateTime,
    excludedProductTokens: Set<Token<PRODUCT>> = setOf(),
    excludedTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>> = setOf(),
    maxResults: Int,
): List<ProductVisitedAt> {
    return RetailerProductVisitQueries.recentlyViewedProductTokens(
        session = this,
        retailerToken = retailerToken,
        lookBackStartAt = lookBackStartAt,
        excludedProductTokens = excludedProductTokens,
        excludedTaxonomyTypeTokens = excludedTaxonomyTypeTokens,
        maxResults = MAX_PRODUCT_VISITS_TO_FETCH,
    )
        // since we want to use the proper index, we fetch last MAX_PRODUCT_VISITS_TO_FETCH product visits
        // which may have duplicate product tokens, and then we extract first maxResult distinct values
        .asSequence()
        .distinctBy { it.productToken }
        .take(maxResults)
        .map { visit ->
            ProductVisitedAt(
                productToken = visit.productToken,
                visitedAt = visit.visitedAt,
            )
        }
        .toList()
}

internal data class ProductVisitedAt(
    val productToken: Token<PRODUCT>,
    val visitedAt: DateTime,
)
