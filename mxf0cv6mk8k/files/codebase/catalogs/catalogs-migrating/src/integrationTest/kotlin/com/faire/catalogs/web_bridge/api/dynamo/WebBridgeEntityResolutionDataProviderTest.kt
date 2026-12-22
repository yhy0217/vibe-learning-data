package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.proto.rfc3339.Timestamp
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeEntityResolutionDataProviderTest {
    @MiskTestModule
    val module = WebBridgeDataProviderTestModule

    @Inject
    private lateinit var entityResolutionDataProvider: WebBridgeEntityResolutionDataProvider

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var clock: Clock

    private val brandToken = "b_test_brand_123".toToken<BRAND>()

    @BeforeEach
    fun setUp() {
        // Create the DynamoDB table for testing
        dynamoDBTableFactory.recreateTableFor(entityResolutionDataProvider)
    }

    @Test
    fun `can store and retrieve entity resolution data`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option1")
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "product1_option1",
            pageToken = "page123",
            hasSameProduct = true,
            faireProductToken = "prod789",
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved).isNotNull()
        with(retrieved!!) {
            assertThat(pageOptionToken).isEqualTo("product1_option1")
            assertThat(pageToken).isEqualTo("page123")
            assertThat(hasSameProduct).isTrue()
            assertThat(faireProductToken).isEqualTo("prod789")
        }
    }

    @Test
    fun `can retrieve multiple entity resolutions by keys`() {
        val key1 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option1")
        val key2 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product2_option1")

        entityResolutionDataProvider.putItem(key1, buildEntityResolutionData().copy(pageOptionToken = "product1_option1", pageToken = "page1"))
        entityResolutionDataProvider.putItem(key2, buildEntityResolutionData().copy(pageOptionToken = "product2_option1", pageToken = "page2"))

        val results = entityResolutionDataProvider.get(listOf(key1, key2))

        assertThat(results).hasSize(2)
        assertThat(results[key1]?.pageToken).isEqualTo("page1")
        assertThat(results[key2]?.pageToken).isEqualTo("page2")
    }

    @Test
    fun `can query all entity resolutions for a brand`() {
        val key1 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option1")
        val key2 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product2_option1")

        entityResolutionDataProvider.putItem(key1, buildEntityResolutionData().copy(pageOptionToken = "product1_option1"))
        entityResolutionDataProvider.putItem(key2, buildEntityResolutionData().copy(pageOptionToken = "product2_option1"))

        val results = entityResolutionDataProvider.queryByBrandToken(brandToken)

        assertThat(results).hasSize(2)
        assertThat(results.map { it.pageOptionToken }).containsExactlyInAnyOrder("product1_option1", "product2_option1")
    }

    @Test
    fun `can query entity resolutions by canonical crawl token`() {
        val key1 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option1")
        val key2 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product2_option1")
        val key3 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product3_option1")

        entityResolutionDataProvider.putItem(
            key1,
            buildEntityResolutionData().copy(pageOptionToken = "product1_option1", canonicalCrawlToken = "crawl_1"),
        )
        entityResolutionDataProvider.putItem(
            key2,
            buildEntityResolutionData().copy(pageOptionToken = "product2_option1", canonicalCrawlToken = "crawl_2"),
        )
        entityResolutionDataProvider.putItem(
            key3,
            buildEntityResolutionData().copy(pageOptionToken = "product3_option1", canonicalCrawlToken = "crawl_1"),
        )

        val results = entityResolutionDataProvider.queryByCanonicalCrawlToken(brandToken, "crawl_1")

        assertThat(results).hasSize(2)
        assertThat(results.map { it.pageOptionToken }).containsExactlyInAnyOrder("product1_option1", "product3_option1")
    }

    @Test
    fun `can query entity resolutions by product token prefix`() {
        val key1 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option1")
        val key2 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product1_option2")
        val key3 = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "product2_option1")

        entityResolutionDataProvider.putItem(key1, buildEntityResolutionData().copy(pageOptionToken = "product1_option1"))
        entityResolutionDataProvider.putItem(key2, buildEntityResolutionData().copy(pageOptionToken = "product1_option2"))
        entityResolutionDataProvider.putItem(key3, buildEntityResolutionData().copy(pageOptionToken = "product2_option1"))

        val results = entityResolutionDataProvider.queryByProductTokenPrefix(brandToken, "product1")

        assertThat(results).hasSize(2)
        assertThat(results.map { it.pageOptionToken }).containsExactlyInAnyOrder("product1_option1", "product1_option2")
    }

    @Test
    fun `not all entity resolution elements are required`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "minimal_data")
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "minimal_data",
            hasSameProduct = false,
            isMatch = false,
            faireProductToken = null,
            faireProductOptionToken = null,
            edgeCaseTag = null,
            imageError = null,
            similarityScore = null,
            canonicalCrawlToken = null,
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved).isNotNull()
        with(retrieved!!) {
            assertThat(hasSameProduct).isFalse()
            assertThat(isMatch).isFalse()
            assertThat(faireProductToken).isNull()
            assertThat(faireProductOptionToken).isNull()
            assertThat(edgeCaseTag).isNull()
            assertThat(imageError).isNull()
            assertThat(similarityScore).isNull()
            assertThat(canonicalCrawlToken).isNull()
        }
    }

    @Test
    fun `hasSameProduct field is persisted and retrieved correctly`() {
        val trueKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "same_product_true")
        val falseKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "same_product_false")

        entityResolutionDataProvider.putItem(
            trueKey,
            buildEntityResolutionData().copy(pageOptionToken = "same_product_true", hasSameProduct = true),
        )
        entityResolutionDataProvider.putItem(
            falseKey,
            buildEntityResolutionData().copy(pageOptionToken = "same_product_false", hasSameProduct = false),
        )

        assertThat(entityResolutionDataProvider.get(listOf(trueKey))[trueKey]?.hasSameProduct).isTrue()
        assertThat(entityResolutionDataProvider.get(listOf(falseKey))[falseKey]?.hasSameProduct).isFalse()
    }

    @Test
    fun `isMatch field is persisted and retrieved correctly`() {
        val trueKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "is_match_true")
        val falseKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "is_match_false")

        entityResolutionDataProvider.putItem(
            trueKey,
            buildEntityResolutionData().copy(pageOptionToken = "is_match_true", isMatch = true),
        )
        entityResolutionDataProvider.putItem(
            falseKey,
            buildEntityResolutionData().copy(pageOptionToken = "is_match_false", isMatch = false),
        )

        assertThat(entityResolutionDataProvider.get(listOf(trueKey))[trueKey]?.isMatch).isTrue()
        assertThat(entityResolutionDataProvider.get(listOf(falseKey))[falseKey]?.isMatch).isFalse()
    }

    @Test
    fun `faireProductOptionToken field is persisted and retrieved correctly`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "with_option_token")
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "with_option_token",
            faireProductOptionToken = "po_faire_option_123",
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved?.faireProductOptionToken).isEqualTo("po_faire_option_123")
    }

    @Test
    fun `edgeCaseTag list is persisted and retrieved correctly`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "with_edge_cases")
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "with_edge_cases",
            edgeCaseTag = listOf("duplicate", "variant", "low_confidence"),
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved?.edgeCaseTag).containsExactly("duplicate", "variant", "low_confidence")
    }

    @Test
    fun `confidence and similarity scores are persisted and retrieved correctly`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "with_scores")
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "with_scores",
            confidenceScore = 0.95,
            similarityScore = 0.88,
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved?.confidenceScore).isEqualTo(0.95)
        assertThat(retrieved?.similarityScore).isEqualTo(0.88)
    }

    @Test
    fun `createdAt timestamp is persisted and retrieved correctly`() {
        val key = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "with_timestamp")
        val timestamp = Timestamp(seconds = 1705315800, nanos = 0) // 2024-01-15T10:30:00Z
        val entry = buildEntityResolutionData().copy(
            pageOptionToken = "with_timestamp",
            createdAt = timestamp,
        )

        entityResolutionDataProvider.putItem(key, entry)

        val retrieved = entityResolutionDataProvider.get(listOf(key))[key]

        assertThat(retrieved?.createdAt).isEqualTo(timestamp)
    }

    @Test
    fun `imageError field is persisted and retrieved correctly`() {
        val trueKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "image_error_true")
        val falseKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, "image_error_false")

        entityResolutionDataProvider.putItem(
            trueKey,
            buildEntityResolutionData().copy(pageOptionToken = "image_error_true", imageError = true),
        )
        entityResolutionDataProvider.putItem(
            falseKey,
            buildEntityResolutionData().copy(pageOptionToken = "image_error_false", imageError = false),
        )

        assertThat(entityResolutionDataProvider.get(listOf(trueKey))[trueKey]?.imageError).isTrue()
        assertThat(entityResolutionDataProvider.get(listOf(falseKey))[falseKey]?.imageError).isFalse()
    }

    private fun buildEntityResolutionData(): WebBridgeEntityResolutionData {
        return WebBridgeEntityResolutionData(
            brandToken = brandToken,
            pageOptionToken = "test_page_option",
            pageToken = "test_page",
            hasSameProduct = false,
            isMatch = false,
            faireProductToken = null,
            faireProductOptionToken = null,
            edgeCaseTag = null,
            imageError = null,
            createdAt = Timestamp(seconds = clock.currentTimeMillis() / 1000),
            similarityScore = null,
            confidenceScore = 0.5,
            canonicalCrawlToken = "test_crawl",
        )
    }
}
