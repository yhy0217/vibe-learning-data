package com.faire.catalogs.web_bridge.search.schemas

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.api.WebBridgeProductData
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserProductData
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserProductOptionData
import com.faire.catalogs.web_bridge.service.search.index.WebBridgeProductIndex
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProductOption
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.rfc3339.Timestamp
import com.google.gson.Gson
import com.google.gson.JsonObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class IndexedWebBridgeProductTest {

    private val gson = Gson()

    @Test
    fun `from maps all fields correctly from WebBridgeProductData`() {
        val productData = WebBridgeProductData(
            brandToken = "b_test_brand".toToken(),
            pageOptionToken = "page123_option456",
            pageToken = "page123",
            url = "https://example.com/product",
            title = "Test Product",
            description = "A test product description",
            categories = listOf("Category1", "Category2"),
            imageUrls = listOf("https://img1.jpg", "https://img2.jpg"),
            price = FaireMoney(amountCents = 1999, currency = "USD"),
            sku = "SKU-123",
            inStock = true,
            options = listOf(
                WebBridgeParserProductOptionData(name = "Color", value = "Red"),
                WebBridgeParserProductOptionData(name = "Size", value = "Large"),
            ),
            canonicalCrawlToken = "crawl_token_1",
            isCanonical = true,
            isActive = true,
            isEligibleProductListing = true,
            heroImageUrl = "https://hero.jpg",
            productOptionOrder = 1,
            bestSellerOrNewProduct = true,
            rtlShouldBeVisible = true,
            rtlRanking = 5,
            rtlIsInitialRtl = false,
            rtlCrawlSequenceNumber = 42,
            rtlIsFinalized = true,
            rtlFreezeAt = Timestamp(seconds = 1705314600, nanos = 0),
            hasSameProduct = false,
            isMatch = false,
            faireProductToken = "p_matched",
            faireProductOptionToken = "po_matched",
            confidenceScore = 0.95,
            similarityScore = 0.87,
            edgeCaseTag = listOf("tag1", "tag2"),
            imageError = false,
            entityResolutionCreatedAt = Timestamp(seconds = 1700000000, nanos = 0),
            relevancePriority = WebBridgeRelevancePriority.TOP,
            relevanceCluster = "cluster_alpha",
            runToken = "run_xyz",
            firstScrapedAt = Timestamp(seconds = 1700000700, nanos = 0),
        )

        val indexedAt = 1700000500000L
        val indexed = IndexedWebBridgeProduct.from(productData, indexedAt)

        assertThat(indexed.token).isEqualTo("page123_option456")
        assertThat(indexed.brandToken).isEqualTo("b_test_brand")
        assertThat(indexed.title).isEqualTo("Test Product")
        assertThat(indexed.description).isEqualTo("A test product description")
        assertThat(indexed.categories).containsExactly("Category1", "Category2")
        assertThat(indexed.imageUrls).containsExactly("https://img1.jpg", "https://img2.jpg")
        assertThat(indexed.priceAmountCents).isEqualTo(1999)
        assertThat(indexed.priceCurrency).isEqualTo("USD")
        assertThat(indexed.sku).isEqualTo("SKU-123")
        assertThat(indexed.inStock).isTrue()
        assertThat(indexed.options).hasSize(2)
        assertThat(indexed.options[0].name).isEqualTo("Color")
        assertThat(indexed.options[0].value).isEqualTo("Red")
        assertThat(indexed.options[1].name).isEqualTo("Size")
        assertThat(indexed.options[1].value).isEqualTo("Large")
        assertThat(indexed.url).isEqualTo("https://example.com/product")
        assertThat(indexed.pageToken).isEqualTo("page123")
        assertThat(indexed.canonicalCrawlToken).isEqualTo("crawl_token_1")
        assertThat(indexed.bestSellerOrNewProduct).isTrue()
        assertThat(indexed.heroImageUrl).isEqualTo("https://hero.jpg")
        assertThat(indexed.productOptionOrder).isEqualTo(1)
        assertThat(indexed.rtlShouldBeVisible).isTrue()
        assertThat(indexed.rtlRanking).isEqualTo(5)
        assertThat(indexed.rtlIsInitialRtl).isFalse()
        assertThat(indexed.rtlCrawlSequenceNumber).isEqualTo(42)
        assertThat(indexed.rtlIsFinalized).isTrue()
        assertThat(indexed.rtlFreezeAt).isEqualTo(1705314600000L)
        assertThat(indexed.isSkipped).isFalse()
        assertThat(indexed.hasSameProduct).isFalse()
        assertThat(indexed.faireProductToken).isEqualTo("p_matched")
        assertThat(indexed.faireProductOptionToken).isEqualTo("po_matched")
        assertThat(indexed.confidenceScore).isEqualTo(0.95)
        assertThat(indexed.similarityScore).isEqualTo(0.87)
        assertThat(indexed.edgeCaseTag).containsExactly("tag1", "tag2")
        assertThat(indexed.imageError).isFalse()
        assertThat(indexed.entityResolutionCreatedAt).isEqualTo(1700000000000L)
        assertThat(indexed.relevancePriority).isEqualTo(WebBridgeRelevancePriority.TOP)
        assertThat(indexed.relevanceCluster).isEqualTo("cluster_alpha")
        assertThat(indexed.runToken).isEqualTo("run_xyz")
        assertThat(indexed.firstScrapedAt).isEqualTo(1700000700000L)
        assertThat(indexed.indexedAt).isEqualTo(indexedAt)
    }

    @Test
    fun `from handles null entity resolution fields`() {
        val productData = WebBridgeProductData(
            brandToken = "b_test_brand".toToken(),
            pageOptionToken = "page123_option456",
            pageToken = "page123",
            url = "https://example.com/product",
            title = "Test Product",
            description = null,
            categories = listOf(),
            imageUrls = listOf(),
            price = null,
            sku = null,
            inStock = null,
            options = listOf(),
            canonicalCrawlToken = null,
            isCanonical = true,
            isActive = true,
            isEligibleProductListing = true,
            heroImageUrl = null,
            productOptionOrder = null,
            bestSellerOrNewProduct = null,
            rtlShouldBeVisible = null,
            rtlRanking = null,
            rtlIsInitialRtl = null,
            rtlCrawlSequenceNumber = null,
            rtlIsFinalized = null,
            rtlFreezeAt = null,
            hasSameProduct = null,
            isMatch = null,
            faireProductToken = null,
            faireProductOptionToken = null,
            confidenceScore = null,
            similarityScore = null,
            edgeCaseTag = null,
            imageError = null,
            entityResolutionCreatedAt = null,
        )

        val indexed = IndexedWebBridgeProduct.from(productData, 1700000000000L)

        assertThat(indexed.description).isNull()
        assertThat(indexed.priceAmountCents).isNull()
        assertThat(indexed.priceCurrency).isNull()
        assertThat(indexed.sku).isNull()
        assertThat(indexed.inStock).isNull()
        assertThat(indexed.canonicalCrawlToken).isNull()
        assertThat(indexed.heroImageUrl).isNull()
        assertThat(indexed.productOptionOrder).isNull()
        assertThat(indexed.bestSellerOrNewProduct).isNull()
        assertThat(indexed.rtlShouldBeVisible).isNull()
        assertThat(indexed.rtlRanking).isNull()
        assertThat(indexed.rtlIsInitialRtl).isNull()
        assertThat(indexed.rtlCrawlSequenceNumber).isNull()
        assertThat(indexed.rtlIsFinalized).isNull()
        assertThat(indexed.rtlFreezeAt).isNull()
        assertThat(indexed.isSkipped).isFalse()
        assertThat(indexed.hasSameProduct).isNull()
        assertThat(indexed.faireProductToken).isNull()
        assertThat(indexed.faireProductOptionToken).isNull()
        assertThat(indexed.confidenceScore).isNull()
        assertThat(indexed.similarityScore).isNull()
        assertThat(indexed.edgeCaseTag).isNull()
        assertThat(indexed.imageError).isNull()
        assertThat(indexed.entityResolutionCreatedAt).isNull()
        assertThat(indexed.relevancePriority).isNull()
        assertThat(indexed.relevanceCluster).isNull()
        assertThat(indexed.runToken).isNull()
        assertThat(indexed.firstScrapedAt).isNull()
    }

    @Test
    fun `WebBridgeProductData_from propagates relevance and runToken fields from parser data`() {
        val parserData = WebBridgeParserProductData(
            pageUrl = "page_token",
            url = "https://example.com/product",
            title = "Test Product",
            description = null,
            categories = listOf(),
            imageUrls = listOf(),
            price = null,
            inStock = null,
            sku = null,
            options = listOf(),
            sortKey = "page_token_option_token",
            canonicalCrawlToken = null,
            bestSellerOrNewProduct = null,
            isCanonical = true,
            relevancePriority = WebBridgeRelevancePriority.TOP,
            relevanceCluster = "cluster_alpha",
            runToken = "run_xyz",
        )

        val productData = WebBridgeProductData.from(
            brandToken = "b_test_brand".toToken(),
            parserData = parserData,
            entityResolution = null,
        )

        assertThat(productData.relevancePriority).isEqualTo(WebBridgeRelevancePriority.TOP)
        assertThat(productData.relevanceCluster).isEqualTo("cluster_alpha")
        assertThat(productData.runToken).isEqualTo("run_xyz")
    }

    @Test
    fun `all declared fields in IndexedWebBridgeProduct have JSON mapping entries`() {
        val mappingJson = IndexedWebBridgeProductTest::class.java
            .getResource(WebBridgeProductIndex.WEB_BRIDGE_PRODUCT_INDEX_MAPPING)!!
            .readText()
        val mappingObject = gson.fromJson(mappingJson, JsonObject::class.java)

        val exceptedFields = setOf("Companion")
        val productDeclaredFields = IndexedWebBridgeProduct::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }

        assertThat(productDeclaredFields).allSatisfy { field ->
            if (field.name !in exceptedFields) {
                assertThat(mappingObject.has(field.name))
                    .withFailMessage("Missing mapping for field: ${field.name}")
                    .isTrue()
            }
        }

        val optionDeclaredFields = IndexedWebBridgeProductOption::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }
        val optionsProperties = mappingObject
            .getAsJsonObject("options")
            .getAsJsonObject("properties")

        assertThat(optionDeclaredFields).allSatisfy { field ->
            assertThat(optionsProperties.has(field.name))
                .withFailMessage("Missing mapping for option field: ${field.name}")
                .isTrue()
        }
    }
}
