package com.faire.catalogs.products.search.indexer

import com.faire.badges.BadgeDataProviderV2
import com.faire.catalogs.products.search.indexer.service.BestsellerBadgeAugmenter
import com.faire.catalogs.products.search.indexer.service.FulfillmentStrategyAugmenter
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenter
import com.faire.catalogs.products.search.indexer.service.RealIndexedProductAugmenterCollection
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Unit coverage for the augmenters whose data source is a mockable collaborator, plus the collection
 * that folds them. [FulfillmentStrategyAugmenter] is exercised separately as a component test because
 * it reads the primary DB through the static [com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries].
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductAugmenterTest {
    @Test
    fun `bestseller augmenter sets isBrandBestseller per product from one batched badge read`() {
        val bestseller = indexedProduct("p_bestseller")
        val nonBestseller = indexedProduct("p_regular")
        val badgeDataProvider = mockk<BadgeDataProviderV2>()
        // A single stubbed batch read serves both products; the augmenter fans it back out per product.
        every {
            badgeDataProvider.get(listOf(bestseller.token.toToken<PRODUCT>(), nonBestseller.token.toToken<PRODUCT>()))
        } returns mapOf(bestseller.token.toToken<PRODUCT>() to listOf(BadgeType.BRAND_BESTSELLER))

        val augmented = BestsellerBadgeAugmenter(badgeDataProvider).augment(listOf(bestseller, nonBestseller))

        assertThat(augmented.single { it.token == bestseller.token }.isBrandBestseller).isTrue()
        assertThat(augmented.single { it.token == nonBestseller.token }.isBrandBestseller).isFalse()
    }

    @Test
    fun `collection applies every registered augmenter`() {
        val renameAugmenter = object : IndexedProductAugmenter {
            override fun augment(products: List<IndexedProduct>) = products.map { it.copy(name = "renamed") }
        }
        val bestsellerAugmenter = object : IndexedProductAugmenter {
            override fun augment(products: List<IndexedProduct>) = products.map { it.copy(isBrandBestseller = true) }
        }
        val collection = RealIndexedProductAugmenterCollection(setOf(renameAugmenter, bestsellerAugmenter))

        val augmented = collection.augment(listOf(indexedProduct("p_test_product"))).single()

        assertThat(augmented.name).isEqualTo("renamed")
        assertThat(augmented.isBrandBestseller).isTrue()
    }

    private fun indexedProduct(token: String): IndexedProduct {
        return IndexedProduct(
            token = token,
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            brandToken = "b_test_brand",
            webBridgeImportJobToken = null,
            productCreatedAt = 0L,
            productUpdatedAt = 0L,
            expectedShipDate = null,
            name = "Test Product",
            taxonomyTypeToken = null,
            brandProductTags = listOf(),
            totalOnHandQuantity = null,
            listingQualityIssues = listOf(),
            listingQualityRecommendations = listOf(),
            backorderable = false,
            preorderable = false,
            options = listOf(),
        )
    }
}
