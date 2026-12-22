package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeParserDataProviderComponentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            bindSet<RedisBackedDataProvider<*, *>> {}
            install(FakeAmazonDynamoDbModule())
            install(FakeCaffeineProviderModule(installWriteModeAdjudicator = true))
            bind<Transactor>().toInstance(FakeTransactor)
        }
    }

    @Inject
    private lateinit var parserDataProvider: WebBridgeParserDataProvider

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    private val brandToken = "b_test_brand_123".toToken<BRAND>()

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(parserDataProvider)
    }

    @Test
    fun `can store and retrieve parser product data`() {
        val key = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product1_option1")
        val productData = buildParserProductData().copy(
            sortKey = "product1_option1",
            title = "Test Product",
            description = "Test Description",
        )

        parserDataProvider.putItem(key, productData)

        val retrieved = parserDataProvider.get(listOf(key))[key]

        assertThat(retrieved).isNotNull()
        with(retrieved!!) {
            assertThat(sortKey).isEqualTo("product1_option1")
            assertThat(title).isEqualTo("Test Product")
            assertThat(description).isEqualTo("Test Description")
        }
    }

    @Test
    fun `can retrieve multiple products by keys`() {
        val key1 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product1_option1")
        val key2 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product2_option1")

        parserDataProvider.putItem(key1, buildParserProductData().copy(sortKey = "product1_option1", title = "Product 1"))
        parserDataProvider.putItem(key2, buildParserProductData().copy(sortKey = "product2_option1", title = "Product 2"))

        val results = parserDataProvider.get(listOf(key1, key2))

        assertThat(results).hasSize(2)
        assertThat(results[key1]?.title).isEqualTo("Product 1")
        assertThat(results[key2]?.title).isEqualTo("Product 2")
    }

    @Test
    fun `can query all products for a brand`() {
        val key1 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product1_option1")
        val key2 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product2_option1")

        parserDataProvider.putItem(key1, buildParserProductData().copy(sortKey = "product1_option1"))
        parserDataProvider.putItem(key2, buildParserProductData().copy(sortKey = "product2_option1"))

        val results = parserDataProvider.queryByBrandToken(brandToken)

        assertThat(results).hasSize(2)
        assertThat(results.map { it.sortKey }).containsExactlyInAnyOrder("product1_option1", "product2_option1")
    }

    @Test
    fun `can query products by brand and page option tokens`() {
        val key1 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product1_option1")
        val key2 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product2_option1")
        val key3 = WebBridgeParserDataProvider.ParserProductKey(brandToken, "product3_option1")

        parserDataProvider.putItem(key1, buildParserProductData().copy(sortKey = "product1_option1"))
        parserDataProvider.putItem(key2, buildParserProductData().copy(sortKey = "product2_option1"))
        parserDataProvider.putItem(key3, buildParserProductData().copy(sortKey = "product3_option1"))

        val results = parserDataProvider.queryByBrandTokenAndPageOptionTokens(
            brandToken = brandToken,
            pageOptionTokens = listOf("product1_option1", "product3_option1"),
        )

        assertThat(results).hasSize(2)
        assertThat(results.map { it.sortKey }).containsExactlyInAnyOrder("product1_option1", "product3_option1")
        assertThat(parserDataProvider.getIfCached(listOf(key1, key3))).isEmpty()
    }

    private fun buildParserProductData(): WebBridgeParserProductData {
        return WebBridgeParserProductData(
            pageUrl = "test_page",
            url = "https://example.com/products/product",
            title = "Test Product",
            description = "Test Description",
            categories = listOf("Category 1"),
            imageUrls = listOf("https://example.com/image.jpg"),
            price = null,
            inStock = true,
            sku = "SKU-001",
            options = listOf(),
            sortKey = "test_sort_key",
            canonicalCrawlToken = "test_crawl_token",
            bestSellerOrNewProduct = null,
            isCanonical = true,
            isActive = true,
            isEligibleProductListing = true,
            heroImageUrl = null,
            productOptionOrder = null,
        )
    }
}
