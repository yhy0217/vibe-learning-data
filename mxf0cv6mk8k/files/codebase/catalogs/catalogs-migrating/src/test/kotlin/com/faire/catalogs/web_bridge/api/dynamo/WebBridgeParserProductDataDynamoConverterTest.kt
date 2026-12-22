package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.rfc3339.Timestamp
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeParserProductDataDynamoConverterTest {
    @Test
    fun `not all product option elements are required`() {
        val productData = buildParserProductData().copy(
            sortKey = "minimal_product",
            title = "Minimal Product",
            price = null,
            inStock = null,
            description = null,
            imageUrls = listOf(),
            options = listOf(),
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved).isNotNull()
        with(retrieved!!) {
            assertThat(title).isEqualTo("Minimal Product")
            assertThat(price).isNull()
            assertThat(inStock).isNull()
            assertThat(description).isNull()
            assertThat(imageUrls).isEmpty()
            assertThat(options).isEmpty()
        }
    }

    @Test
    fun `price is correctly serialized and deserialized`() {
        val productData = buildParserProductData().copy(
            sortKey = "priced_product",
            price = FaireMoney(amountCents = 12500, currency = "USD"),
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.price?.amountCents).isEqualTo(12500L)
        assertThat(retrieved?.price?.currency).isEqualTo("USD")
    }

    @Test
    fun `options are correctly serialized and deserialized`() {
        val productData = buildParserProductData().copy(
            sortKey = "option_product",
            options = listOf(
                WebBridgeParserProductOptionData("Color", "Red"),
                WebBridgeParserProductOptionData("Size", "Large"),
            ),
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.options).hasSize(2)
        assertThat(retrieved?.options?.find { it.name == "Color" }?.value).isEqualTo("Red")
        assertThat(retrieved?.options?.find { it.name == "Size" }?.value).isEqualTo("Large")
    }

    @Test
    fun `isActive field is persisted and retrieved correctly`() {
        val activeRetrieved = roundTrip(buildParserProductData().copy(sortKey = "active_product", isActive = true))
        val inactiveRetrieved = roundTrip(buildParserProductData().copy(sortKey = "inactive_product", isActive = false))

        assertThat(activeRetrieved?.isActive).isTrue()
        assertThat(inactiveRetrieved?.isActive).isFalse()
    }

    @Test
    fun `isCanonical field is persisted and retrieved correctly`() {
        val canonicalRetrieved =
            roundTrip(buildParserProductData().copy(sortKey = "canonical_product", isCanonical = true))
        val nonCanonicalRetrieved =
            roundTrip(buildParserProductData().copy(sortKey = "non_canonical_product", isCanonical = false))

        assertThat(canonicalRetrieved?.isCanonical).isTrue()
        assertThat(nonCanonicalRetrieved?.isCanonical).isFalse()
    }

    @Test
    fun `isEligibleProductListing field is persisted and retrieved correctly`() {
        val eligibleRetrieved =
            roundTrip(buildParserProductData().copy(sortKey = "eligible_product", isEligibleProductListing = true))
        val ineligibleRetrieved =
            roundTrip(buildParserProductData().copy(sortKey = "ineligible_product", isEligibleProductListing = false))

        assertThat(eligibleRetrieved?.isEligibleProductListing).isTrue()
        assertThat(ineligibleRetrieved?.isEligibleProductListing).isFalse()
    }

    @Test
    fun `heroImageUrl field is persisted and retrieved correctly`() {
        val productData = buildParserProductData().copy(
            sortKey = "hero_product",
            heroImageUrl = "https://example.com/hero.jpg",
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.heroImageUrl).isEqualTo("https://example.com/hero.jpg")
    }

    @Test
    fun `productOptionOrder field is persisted and retrieved correctly`() {
        val productData = buildParserProductData().copy(
            sortKey = "ordered_product",
            productOptionOrder = 5,
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.productOptionOrder).isEqualTo(5)
    }

    @Test
    fun `relevance fields and runToken roundtrip through the converter`() {
        val productData = buildParserProductData().copy(
            sortKey = "relevance_product",
            relevancePriority = WebBridgeRelevancePriority.TOP,
            relevanceCluster = "cluster_alpha",
            runToken = "run_xyz",
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.relevancePriority).isEqualTo(WebBridgeRelevancePriority.TOP)
        assertThat(retrieved?.relevanceCluster).isEqualTo("cluster_alpha")
        assertThat(retrieved?.runToken).isEqualTo("run_xyz")
    }

    @Test
    fun `firstScrapedAt roundtrips through the converter`() {
        val firstScrapedAt = Timestamp(seconds = 1700000700, nanos = 0)
        val productData = buildParserProductData().copy(
            sortKey = "scraped_product",
            firstScrapedAt = firstScrapedAt,
        )

        val retrieved = roundTrip(productData)

        assertThat(retrieved?.firstScrapedAt?.seconds).isEqualTo(firstScrapedAt.seconds)
    }

    @Test
    fun `sku stored as number in dynamo is correctly converted to string`() {
        val item = rawItem(sortKey = "numeric_sku_product", extraAttributes = mapOf("sku" to 12345))

        val retrieved = WebBridgeParserProductDataDynamoConverter.fromItem(item)

        assertThat(retrieved?.sku).isEqualTo("12345")
    }

    @Test
    fun `relevance_priority stored as enum-name string in dynamo is parsed to enum`() {
        val item = rawItem(
            sortKey = "string_relevance_product",
            extraAttributes = mapOf("relevance_priority" to "MEDIUM"),
        )

        val retrieved = WebBridgeParserProductDataDynamoConverter.fromItem(item)

        assertThat(retrieved?.relevancePriority).isEqualTo(WebBridgeRelevancePriority.MEDIUM)
    }

    @ParameterizedTest(name = "relevance_priority \"{0}\" stored in dynamo is parsed to {1}")
    @CsvSource(
        // DS-written: lowercase
        "low,    LOW",
        "medium, MEDIUM",
        "top,    TOP",
        // BE-written: uppercase
        "LOW,    LOW",
        "MEDIUM, MEDIUM",
        "TOP,    TOP",
        // Defensive: mixed-case shouldn't drop the enum on the floor either
        "Low,    LOW",
        "Medium, MEDIUM",
        "Top,    TOP",
    )
    fun `relevance_priority parsing is case-insensitive across DS and BE write paths`(
        rawValue: String,
        expected: WebBridgeRelevancePriority,
    ) {
        // Case-insensitive parsing matters because the DS-side parser writes lowercase values
        // (e.g. "low", "medium", "top") while the BE-side serializer uses the enum's uppercase
        // name. Without normalization, DS-written records resolve to null and get dropped from
        // the search index.
        val item = rawItem(
            sortKey = "case_${rawValue}_relevance_product",
            extraAttributes = mapOf("relevance_priority" to rawValue),
        )

        val retrieved = WebBridgeParserProductDataDynamoConverter.fromItem(item)

        assertThat(retrieved?.relevancePriority).isEqualTo(expected)
    }

    @Test
    fun `relevance_priority with unrecognized value is treated as null`() {
        val item = rawItem(
            sortKey = "garbage_relevance_product",
            extraAttributes = mapOf("relevance_priority" to "not_a_real_tier"),
        )

        val retrieved = WebBridgeParserProductDataDynamoConverter.fromItem(item)

        assertThat(retrieved?.relevancePriority).isNull()
    }

    private fun roundTrip(productData: WebBridgeParserProductData): WebBridgeParserProductData? {
        val key = DynamoDBKey(
            partition = "brand_token" to BRAND_TOKEN_ID,
            sort = "page_option_token" to productData.sortKey,
        )
        val attributes = WebBridgeParserProductDataDynamoConverter.toAttributes(productData)
        return WebBridgeParserProductDataDynamoConverter.fromItem(DynamoDBItem.generateItem(key, attributes))
    }

    private fun rawItem(sortKey: String, extraAttributes: Map<String, Any>): DynamoDBItem {
        val key = DynamoDBKey(
            partition = "brand_token" to BRAND_TOKEN_ID,
            sort = "page_option_token" to sortKey,
        )
        val attributes = mapOf(
            "page_url" to "test_page",
            "url" to "https://example.com/product",
            "product_title" to "Test Product",
            "product_category" to listOf("Category"),
            "images" to listOf<String>(),
            "is_canonical" to true,
            "is_active" to true,
        ) + extraAttributes

        return DynamoDBItem.generateItem(key, attributes)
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

private const val BRAND_TOKEN_ID = "b_test_brand_123"
