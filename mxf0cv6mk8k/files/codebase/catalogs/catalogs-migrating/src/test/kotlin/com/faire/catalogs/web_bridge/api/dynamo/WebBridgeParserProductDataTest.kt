package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeParserProductDataTest {
    @Test
    fun `canBeImported returns true when product is active, canonical, and eligible`() {
        val productData = buildParserProductData().copy(
            isActive = true,
            isCanonical = true,
            isEligibleProductListing = true,
        )

        assertThat(productData.canBeImported()).isTrue()
    }

    @Test
    fun `canBeImported returns false when product is not active`() {
        val productData = buildParserProductData().copy(
            isActive = false,
            isCanonical = true,
            isEligibleProductListing = true,
        )

        assertThat(productData.canBeImported()).isFalse()
    }

    @Test
    fun `canBeImported returns false when product is not canonical`() {
        val productData = buildParserProductData().copy(
            isActive = true,
            isCanonical = false,
            isEligibleProductListing = true,
        )

        assertThat(productData.canBeImported()).isFalse()
    }

    @Test
    fun `canBeImported returns false when product is not eligible`() {
        val productData = buildParserProductData().copy(
            isActive = true,
            isCanonical = true,
            isEligibleProductListing = false,
        )

        assertThat(productData.canBeImported()).isFalse()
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
