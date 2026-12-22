package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.layout.persistence.ProductBasedCollectionQueries.PublishedCollectionItem
import com.faire.proto.data.Product

/**
 * Pure logic for the brand-page "Collections" node, mirroring the monolith's
 * `ProductBasedCollection.sq#countProductBasedCollections`: a collection is counted when at least one of its items
 * survives the visibility predicates.
 */
internal object BrandPublishedCollectionCountResolver {
    data class ProductFilterData(
        val lifecycleState: Product.LifecycleState,
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        val immediatelyOrderableOptionsCount: Long,
    )

    data class Result(
        val count: Long,
        val visibleCollectionTokens: Set<Token<PRODUCT_BASED_COLLECTION>>,
    )

    fun resolve(
        items: List<PublishedCollectionItem>,
        productFilterData: Map<Token<PRODUCT>, ProductFilterData>,
        geoRestrictedProductTokens: Set<Token<PRODUCT>>,
        excludeTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        canViewPreorderProducts: Boolean,
    ): Result {
        val survivingItems = items.filter { item ->
            itemSurvives(
                productToken = item.productToken,
                product = productFilterData[item.productToken],
                geoRestrictedProductTokens = geoRestrictedProductTokens,
                excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                canViewPreorderProducts = canViewPreorderProducts,
            )
        }
        val visibleCollectionTokens = survivingItems.mapToSet { it.collectionToken }
        return Result(
            count = visibleCollectionTokens.size.toLong(),
            visibleCollectionTokens = visibleCollectionTokens,
        )
    }

    private fun itemSurvives(
        productToken: Token<PRODUCT>,
        product: ProductFilterData?,
        geoRestrictedProductTokens: Set<Token<PRODUCT>>,
        excludeTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        canViewPreorderProducts: Boolean,
    ): Boolean {
        if (product == null) return false

        if (product.lifecycleState != Product.LifecycleState.PUBLISHED) return false

        val taxonomyTypeToken = product.taxonomyTypeToken
        if (taxonomyTypeToken != null && taxonomyTypeToken in excludeTaxonomyTypeTokens) return false

        if (productToken in geoRestrictedProductTokens) return false

        if (!canViewPreorderProducts && product.immediatelyOrderableOptionsCount == 0L) return false

        return true
    }
}
