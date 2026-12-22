package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class BrandNewProductsCountFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fetcher: BrandNewProductsCountFetcher

    @Test
    fun `counts only published for-sale products from the last 30 days`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token

        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            firstPurchasableAt = clock.currentDateTime(),
        )
        clock.advance(Duration.ofDays(31))

        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            firstPurchasableAt = clock.currentDateTime().minusDays(10),
        )
        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            firstPurchasableAt = clock.currentDateTime().minusDays(29),
        )
        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.DRAFT,
            firstPurchasableAt = clock.currentDateTime().minusDays(5),
        )
        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            state = Product.State.NOT_FOR_SALE,
            firstPurchasableAt = clock.currentDateTime().minusDays(5),
        )

        val result = fetcher.getNewProductsCountsFixed30Days(setOf(brandToken))

        assertThat(result).containsExactlyEntriesOf(mapOf(brandToken to 2L))
    }

    @Test
    fun `returns empty map for empty input`() {
        val result = fetcher.getNewProductsCountsFixed30Days(setOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty for brands with no products`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token

        val result = fetcher.getNewProductsCountsFixed30Days(setOf(brandToken))

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns cached result on subsequent calls`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token

        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            firstPurchasableAt = clock.currentDateTime().minusDays(5),
        )

        val firstResult = fetcher.getNewProductsCountsFixed30Days(setOf(brandToken))
        assertThat(firstResult).containsEntry(brandToken, 1L)

        // Add another product — should not appear because the result is cached
        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            firstPurchasableAt = clock.currentDateTime().minusDays(1),
        )

        val cachedResult = fetcher.getNewProductsCountsFixed30Days(setOf(brandToken))
        assertThat(cachedResult).containsEntry(brandToken, 1L)
    }
}
