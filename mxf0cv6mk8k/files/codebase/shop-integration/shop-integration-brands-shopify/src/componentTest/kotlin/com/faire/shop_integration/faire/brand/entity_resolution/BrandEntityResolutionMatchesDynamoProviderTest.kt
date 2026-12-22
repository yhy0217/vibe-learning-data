package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandEntityResolutionMatchesDynamoProviderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var provider: BrandEntityResolutionMatchesDynamoProvider

    private val brandToken = "b_brand1".toToken<BRAND>()
    private val otherBrandToken = "b_brand2".toToken<BRAND>()
    private val sortedRunIds = List(3) { TokenCharGenerators.SECURE.generate() }.sorted()
    private val earlierRunId = sortedRunIds[0]
    private val runId = sortedRunIds[1]
    private val laterRunId = sortedRunIds[2]
    private val prefixedRunIdSortingBefore = "${runId}2"
    private val prefixedRunIdSortingAfter = "${runId}z"
    private val first = match(runId, shopifyProductId = 100, shopifyVariantExternalId = 1)
    private val second = match(runId, shopifyProductId = 100, shopifyVariantExternalId = 2)
    private val third = match(runId, shopifyProductId = 200, shopifyVariantExternalId = 3)

    @Test
    fun `first page returns the run's items in sort key order up to the limit`() {
        seed(listOf(third, first, second))

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = null, limit = 2)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(first, second), hasMore = true))
    }

    @Test
    fun `page after a cursor starts after that key`() {
        seed(listOf(first, second, third))

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = first.runItemKey, limit = 1)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(second), hasMore = true))
    }

    @Test
    fun `other runs of the same brand are excluded`() {
        seed(
            listOf(
                match(earlierRunId, shopifyProductId = 100, shopifyVariantExternalId = 1),
                first,
                match(prefixedRunIdSortingBefore, shopifyProductId = 100, shopifyVariantExternalId = 1),
                match(prefixedRunIdSortingAfter, shopifyProductId = 100, shopifyVariantExternalId = 1),
                match(laterRunId, shopifyProductId = 100, shopifyVariantExternalId = 1),
            ),
        )

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = null, limit = 10)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(first), hasMore = false))
    }

    @Test
    fun `other brands' items are excluded`() {
        seed(
            listOf(
                first,
                second.copy(brandToken = otherBrandToken),
            ),
        )

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = null, limit = 10)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(first), hasMore = false))
    }

    @Test
    fun `last page with fewer items than the limit has no more`() {
        seed(listOf(first, second))

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = first.runItemKey, limit = 2)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(second), hasMore = false))
    }

    @Test
    fun `last page filled to the limit by another run's items has no more`() {
        seed(
            listOf(
                first,
                second,
                match(laterRunId, shopifyProductId = 100, shopifyVariantExternalId = 1),
                match(laterRunId, shopifyProductId = 100, shopifyVariantExternalId = 2),
            ),
        )

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = first.runItemKey, limit = 2)

        assertThat(page).isEqualTo(BrandEntityResolutionMatchPage(items = listOf(second), hasMore = false))
    }

    @Test
    fun `every column maps onto the match`() {
        val expected = BrandEntityResolutionMatch(
            brandToken = brandToken,
            runItemKey = runItemKey(runId, shopifyProductId = 987_654_321L, shopifyVariantExternalId = 123_456_789L),
            model = "entity_resolution_v2",
            shopifyProductId = 987_654_321L,
            shopifyVariantExternalId = 123_456_789L,
            faireOptionToken = "po_option1".toToken(),
            confidenceScore = 0.875,
        )
        seed(listOf(expected))

        val page = provider.readRunPage(brandToken, runId, afterRunItemKey = null, limit = 10)

        assertThat(page.items).containsExactly(expected)
    }

    @Test
    fun `limit above the maximum is rejected`() {
        assertThatThrownBy { provider.readRunPage(brandToken, runId, afterRunItemKey = null, limit = 1_001) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun match(
        runId: String,
        shopifyProductId: Long,
        shopifyVariantExternalId: Long,
    ): BrandEntityResolutionMatch {
        return BrandEntityResolutionMatch(
            brandToken = brandToken,
            runItemKey = runItemKey(runId, shopifyProductId, shopifyVariantExternalId),
            model = "model",
            shopifyProductId = shopifyProductId,
            shopifyVariantExternalId = shopifyVariantExternalId,
            faireOptionToken = "po_$shopifyVariantExternalId".toToken(),
            confidenceScore = 0.9,
        )
    }

    private fun runItemKey(runId: String, shopifyProductId: Long, shopifyVariantExternalId: Long): String {
        return listOf(runId, shopifyProductId, shopifyVariantExternalId)
            .joinToString(BrandEntityResolutionMatchesTableDef.RUN_ITEM_KEY_SEPARATOR)
    }

    private fun seed(matches: List<BrandEntityResolutionMatch>) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = provider,
            keyToValue = matches.associateBy { it.brandToken to it.runItemKey },
        )
    }
}
