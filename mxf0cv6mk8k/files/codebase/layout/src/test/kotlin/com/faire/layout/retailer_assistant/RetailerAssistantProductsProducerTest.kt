package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason
import com.faire.layout.retailer_assistant.RetailerAssistantOptionPricer.ProductPricing
import com.faire.layout.retailer_assistant.RetailerAssistantProductStateLoader.ProductState
import com.faire.layout.retailer_assistant.RetailerAssistantProductTextLoader.ProductText
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val GIFT_STORE_GROUP = "Gifts, Crafts & Stationery"
private const val APPAREL_STORE_GROUP = "Apparel & Fashion"
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val CLEANED_STORE_GROUPS = listOf(GIFT_STORE_GROUP, APPAREL_STORE_GROUP)
private val TRENDING_SIGNALS = ProductBISignalsEntry(
    isTrending = true,
    bestsellerStoreGroups = listOf(GIFT_STORE_GROUP, APPAREL_STORE_GROUP),
)

@TagProductArea(ProductArea.AI_TOOLS)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerAssistantProductsProducerTest {
    private val producer = RetailerAssistantProductsProducer(
        deliveryEstimator = mockk {
            every { preorderShipWindow(any(), any(), any()) } returns null
            every { estimateProduct(any(), any(), any(), any(), any(), any()) } returns
                RetailerAssistantProduct.DeliveryEstimate()
        },
    )

    @Test
    fun `sets performance when all lookups succeed`() {
        val product = produce(
            productBadges = Result.success(mapOf(PRODUCT_TOKEN to listOf(BadgeType.FAIRE_BESTSELLER))),
            productBiSignals = Result.success(mapOf(PRODUCT_TOKEN to TRENDING_SIGNALS)),
        )

        assertThat(product.performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = true,
                isBrandBestSeller = false,
                isTrending = true,
                bestsellerStoreGroups = CLEANED_STORE_GROUPS,
            ),
        )
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `cleans blank, unmapped, and duplicate bestsellerStoreGroups from product_bi_signals`() {
        val unmappedOnlyToken = Token.generate<PRODUCT>()
        val emptyToken = Token.generate<PRODUCT>()
        val products = produceBatch(
            productTokens = listOf(PRODUCT_TOKEN, unmappedOnlyToken, emptyToken),
            productBadges = Result.success(
                mapOf(
                    PRODUCT_TOKEN to listOf(),
                    unmappedOnlyToken to listOf(),
                    emptyToken to listOf(),
                ),
            ),
            productBiSignals = Result.success(
                mapOf(
                    PRODUCT_TOKEN to ProductBISignalsEntry(
                        isTrending = true,
                        bestsellerStoreGroups = listOf(
                            "",
                            "(Unmapped/General)",
                            " $GIFT_STORE_GROUP ",
                            APPAREL_STORE_GROUP,
                            GIFT_STORE_GROUP,
                        ),
                    ),
                    unmappedOnlyToken to ProductBISignalsEntry(
                        isTrending = false,
                        bestsellerStoreGroups = listOf("   ", "(Unmapped/General)", " (unmapped/general) "),
                    ),
                    emptyToken to ProductBISignalsEntry(),
                ),
            ),
        )

        assertThat(products.map { it.performance }).containsExactly(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = true,
                bestsellerStoreGroups = CLEANED_STORE_GROUPS,
            ),
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
        )
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `leaves badge fields unset and records a timeout while preserving BI fields when badges time out`() {
        val product = produce(
            productBadges = Result.failure(RuntimeTimeoutException("badges timed out")),
            productBiSignals = Result.success(mapOf(PRODUCT_TOKEN to TRENDING_SIGNALS)),
        )

        with(product.performance!!) {
            assertThat(isFaireBestSeller).isNull()
            assertThat(isBrandBestSeller).isNull()
            assertThat(isTrending).isTrue()
            assertThat(bestsellerStoreGroups).isEqualTo(CLEANED_STORE_GROUPS)
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BADGES, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `leaves BI fields unset and records a failure while preserving badge fields when BI signals fail`() {
        val product = produce(
            productBadges = Result.success(mapOf(PRODUCT_TOKEN to listOf(BadgeType.BRAND_BESTSELLER))),
            productBiSignals = Result.failure(IllegalStateException("bi signals unavailable")),
        )

        with(product.performance!!) {
            assertThat(isFaireBestSeller).isFalse()
            assertThat(isBrandBestSeller).isTrue()
            assertThat(isTrending).isNull()
            assertThat(bestsellerStoreGroups).isEmpty()
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BI_SIGNALS, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `leaves BI fields unset and records a timeout while preserving badge fields when BI signals time out`() {
        val product = produce(
            productBadges = Result.success(mapOf(PRODUCT_TOKEN to listOf(BadgeType.FAIRE_BESTSELLER))),
            productBiSignals = Result.failure(RuntimeTimeoutException("bi signals timed out")),
        )

        with(product.performance!!) {
            assertThat(isFaireBestSeller).isTrue()
            assertThat(isBrandBestSeller).isFalse()
            assertThat(isTrending).isNull()
            assertThat(bestsellerStoreGroups).isEmpty()
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BI_SIGNALS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `leaves performance unset and records both failures when both badges and BI signals fail`() {
        val product = produce(
            productBadges = Result.failure(IllegalStateException("badges unavailable")),
            productBiSignals = Result.failure(RuntimeTimeoutException("bi signals timed out")),
        )

        assertThat(product.performance).isNull()
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BADGES, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BI_SIGNALS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
    }

    @Test
    fun `preserves returned performance fields and records one failure per incomplete loader`() {
        val products = produceBatch(
            productTokens = listOf(PRODUCT_TOKEN, Token.generate<PRODUCT>(), Token.generate<PRODUCT>()),
            productBadges = Result.success(mapOf(PRODUCT_TOKEN to listOf(BadgeType.FAIRE_BESTSELLER))),
            productBiSignals = Result.success(mapOf(PRODUCT_TOKEN to TRENDING_SIGNALS)),
        )

        assertThat(products.first().performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = true,
                isBrandBestSeller = false,
                isTrending = true,
                bestsellerStoreGroups = CLEANED_STORE_GROUPS,
            ),
        )
        assertThat(products.drop(1)).allSatisfy { product ->
            assertThat(product.performance).isNull()
        }
        assertBadgeAndBiSignalFailures()
    }

    @Test
    fun `leaves performance unset when the product key is omitted from both provider results`() {
        val product = produce(
            productBadges = Result.success(mapOf()),
            productBiSignals = Result.success(mapOf()),
        )

        assertThat(product.performance).isNull()
        assertBadgeAndBiSignalFailures()
    }

    @Test
    fun `returns empty without recording loader metrics when there are no visible products`() {
        val products = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            pageProductsByToken = mapOf(),
            pricingByProductToken = mapOf(),
            text = emptyProductText(),
            state = emptyProductState(),
            brandTokensHidingPreorders = setOf(),
            activeBrandsByToken = mapOf(),
            localizedDataByProductToken = mapOf(),
            categoryPathsByTaxonomyTypeToken = mapOf(),
            orderedBrandTokens = setOf(),
            deliveryContext = emptyDeliveryContext(),
            productBadges = Result.failure(IllegalStateException("badges unavailable")),
            productBiSignals = Result.failure(IllegalStateException("bi signals unavailable")),
        )

        assertThat(products).isEmpty()
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `forwards attributes from ProductText onto returned products`() {
        val otherProductToken = Token.generate<PRODUCT>()
        val expectedAttributes = listOf(
            RetailerAssistantProduct.ProductAttribute(name = "Care", values = listOf("Hand wash")),
            RetailerAssistantProduct.ProductAttribute(name = "Material", values = listOf("Stoneware")),
        )
        val brand = LayoutBrand(token = BRAND_TOKEN.id, active = true, name = "Brand Co")
        val products = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(maxOptionsPerProduct = 0),
            pageProductsByToken = listOf(PRODUCT_TOKEN, otherProductToken).associateWith { token ->
                RetailerAssistantPageProduct(
                    product = LayoutProduct(
                        token = token.id,
                        brandToken = BRAND_TOKEN.id,
                        machineTranslatedEnglishName = "Stoneware mug",
                    ),
                    options = listOf(),
                )
            },
            pricingByProductToken = listOf(PRODUCT_TOKEN, otherProductToken).associateWith {
                ProductPricing(optionPricesByToken = mapOf(), ranges = null)
            },
            text = ProductText(
                attributesByProductToken = mapOf(PRODUCT_TOKEN to expectedAttributes),
                localizedTaxonomyTypesByToken = mapOf(),
                variationStringIdsByProductToken = mapOf(),
                variationTranslations = mapOf(),
            ),
            state = emptyProductState(),
            brandTokensHidingPreorders = setOf(),
            activeBrandsByToken = mapOf(BRAND_TOKEN to brand),
            localizedDataByProductToken = mapOf(),
            categoryPathsByTaxonomyTypeToken = mapOf(),
            orderedBrandTokens = setOf(),
            deliveryContext = emptyDeliveryContext(),
            productBadges = Result.success(mapOf()),
            productBiSignals = Result.success(mapOf()),
        )

        assertThat(products.first().attributes).isEqualTo(expectedAttributes)
        assertThat(products.last().attributes).isEmpty()
    }

    private fun assertBadgeAndBiSignalFailures() {
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BADGES, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.PRODUCT_BI_SIGNALS, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
    }

    private fun produce(
        productBadges: Result<Map<Token<PRODUCT>, List<BadgeType>>>,
        productBiSignals: Result<Map<Token<PRODUCT>, ProductBISignalsEntry>>,
    ): RetailerAssistantProduct {
        return produceBatch(listOf(PRODUCT_TOKEN), productBadges, productBiSignals).single()
    }

    private fun produceBatch(
        productTokens: List<Token<PRODUCT>>,
        productBadges: Result<Map<Token<PRODUCT>, List<BadgeType>>>,
        productBiSignals: Result<Map<Token<PRODUCT>, ProductBISignalsEntry>>,
    ): List<RetailerAssistantProduct> {
        val brand = LayoutBrand(token = BRAND_TOKEN.id, active = true, name = "Brand Co")
        return producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(maxOptionsPerProduct = 0),
            pageProductsByToken = productTokens.associateWith { token ->
                RetailerAssistantPageProduct(
                    product = LayoutProduct(
                        token = token.id,
                        brandToken = BRAND_TOKEN.id,
                        machineTranslatedEnglishName = "Stoneware mug",
                    ),
                    options = listOf(),
                )
            },
            pricingByProductToken = productTokens.associateWith {
                ProductPricing(optionPricesByToken = mapOf(), ranges = null)
            },
            text = emptyProductText(),
            state = emptyProductState(),
            brandTokensHidingPreorders = setOf(),
            activeBrandsByToken = mapOf(BRAND_TOKEN to brand),
            localizedDataByProductToken = mapOf(),
            categoryPathsByTaxonomyTypeToken = mapOf(),
            orderedBrandTokens = setOf(),
            deliveryContext = emptyDeliveryContext(),
            productBadges = productBadges,
            productBiSignals = productBiSignals,
        )
    }

    private fun emptyProductText(): ProductText {
        return ProductText(
            attributesByProductToken = mapOf(),
            localizedTaxonomyTypesByToken = mapOf(),
            variationStringIdsByProductToken = mapOf(),
            variationTranslations = mapOf(),
        )
    }

    private fun emptyProductState(): ProductState {
        return ProductState(
            delistedProductTokens = setOf(),
            orderabilityCountsByProductToken = mapOf(),
            prepackSettingsByProductToken = mapOf(),
            leadTimeOverridesByProductToken = mapOf(),
        )
    }

    private fun emptyDeliveryContext(): RetailerAssistantDeliveryContext {
        return RetailerAssistantDeliveryContext(
            retailerToken = RETAILER_TOKEN,
            shipsTo = null,
            shipsFromByAddressToken = mapOf(),
        )
    }
}
