package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.badges.BadgeDataProviderV2
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.badges.Badge.BadgeType
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Thread-safe storage for pre-fetched badges
private val cachedBadges = ThreadLocal<Map<Token<PRODUCT>, List<BadgeType>>>()

/**
 * Calculates the bestseller status for an indexed product.
 * Fetching badge data from DynamoDB happens in separate function call, so it is not part of database transaction.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductBestsellerCalculator @Inject constructor(
    private val badgeDataProvider: BadgeDataProviderV2,
) : IndexedProductStateCalculator {
    override fun initializeBatchBeforeCalculation(productTokens: Collection<Token<PRODUCT>>) {
        cachedBadges.set(badgeDataProvider.get(productTokens.toList()))
    }

    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): BestsellerUpdateProduct {
        val productToken = dbProduct.token

        val badges = cachedBadges.get() ?: mapOf()
        val isBrandBestseller = badges
            .getOrElse(productToken) { listOf() }
            .any { it == BadgeType.BRAND_BESTSELLER }

        return BestsellerUpdateProduct(
            token = productToken.id,
            isBrandBestseller = isBrandBestseller,
        )
    }
}

/**
 * Represents the bestseller data of an indexed product.
 */
internal data class BestsellerUpdateProduct(
    override val token: String,
    val isBrandBestseller: Boolean,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::isBrandBestseller.name to isBrandBestseller,
    )
}
