package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.service.IndexedProductShadowComparator
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductListingQualityIssueType.DESCRIPTION_LENGTH
import com.faire.proto.data.ProductListingQualityIssueType.TITLE_LENGTH
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductShadowComparatorTest {
    private val comparator = IndexedProductShadowComparator()

    @Test
    fun `identical documents match`() {
        val result = comparator.compare(baseProduct(), baseProduct())

        assertThat(result.matched).isTrue()
        assertThat(result.differingFields).isEmpty()
    }

    @Test
    fun `list-valued fields are compared order-insensitively`() {
        val calculator = baseProduct().copy(
            brandProductTags = listOf("a", "b", "c"),
            productBasedCollectionTokens = listOf("c_1", "c_2"),
            options = listOf(option("po_a"), option("po_b")),
        )
        val newPipeline = baseProduct().copy(
            brandProductTags = listOf("c", "a", "b"),
            productBasedCollectionTokens = listOf("c_2", "c_1"),
            options = listOf(option("po_b"), option("po_a")),
        )

        assertThat(comparator.compare(calculator, newPipeline).matched).isTrue()
    }

    @Test
    fun `scalar mismatch reports the differing field`() {
        val calculator = baseProduct().copy(name = "Calculator Name", totalOnHandQuantity = 10L)
        val newPipeline = baseProduct().copy(name = "New Name", totalOnHandQuantity = 12L)

        val result = comparator.compare(calculator, newPipeline)

        assertThat(result.matched).isFalse()
        assertThat(result.differingFields).containsExactlyInAnyOrder("name", "totalOnHandQuantity")
    }

    @Test
    fun `option content mismatch reports the options field`() {
        val calculator = baseProduct().copy(options = listOf(option("po_a", fulfillmentStrategy = "FULFILLED_BY_BRAND")))
        val newPipeline = baseProduct().copy(options = listOf(option("po_a", fulfillmentStrategy = "FULFILLED_BY_FAIRE")))

        val result = comparator.compare(calculator, newPipeline)

        assertThat(result.matched).isFalse()
        assertThat(result.differingFields).containsExactly("options")
    }

    @Test
    fun `listing-quality issues and recommendations are compared order-insensitively`() {
        val calculator = baseProduct().copy(
            listingQualityIssues = listOf(TITLE_LENGTH, DESCRIPTION_LENGTH),
            listingQualityRecommendations = listOf(TITLE, DESCRIPTION),
        )
        val newPipeline = baseProduct().copy(
            listingQualityIssues = listOf(DESCRIPTION_LENGTH, TITLE_LENGTH),
            listingQualityRecommendations = listOf(DESCRIPTION, TITLE),
        )

        assertThat(comparator.compare(calculator, newPipeline).matched).isTrue()
    }

    @Test
    fun `bestseller flag mismatch reports the isBrandBestseller field`() {
        val calculator = baseProduct().copy(isBrandBestseller = true)
        val newPipeline = baseProduct().copy(isBrandBestseller = false)

        val result = comparator.compare(calculator, newPipeline)

        assertThat(result.matched).isFalse()
        assertThat(result.differingFields).containsExactly("isBrandBestseller")
    }

    @Test
    fun `web bridge import job token mismatch reports the field`() {
        val calculator = baseProduct().copy(webBridgeImportJobToken = "wbij_1")
        val newPipeline = baseProduct().copy(webBridgeImportJobToken = null)

        val result = comparator.compare(calculator, newPipeline)

        assertThat(result.matched).isFalse()
        assertThat(result.differingFields).containsExactly("webBridgeImportJobToken")
    }

    @Test
    fun `reordering options does not mask a content difference`() {
        val calculator = baseProduct().copy(
            options = listOf(option("po_a"), option("po_b").copy(sku = "SKU-1")),
        )
        val newPipeline = baseProduct().copy(
            options = listOf(option("po_b").copy(sku = "SKU-2"), option("po_a")),
        )

        val result = comparator.compare(calculator, newPipeline)

        assertThat(result.matched).isFalse()
        assertThat(result.differingFields).containsExactly("options")
    }

    private fun baseProduct(): IndexedProduct = IndexedProduct(
        token = "p_1",
        lifecycleState = PUBLISHED,
        state = FOR_SALE,
        brandToken = "b_1",
        webBridgeImportJobToken = null,
        productCreatedAt = 1000L,
        productUpdatedAt = 2000L,
        expectedShipDate = null,
        name = "Product",
        taxonomyTypeToken = null,
        brandProductTags = listOf(),
        totalOnHandQuantity = null,
        listingQualityIssues = listOf(),
        listingQualityRecommendations = listOf(),
        backorderable = false,
        preorderable = false,
        options = listOf(),
    )

    private fun option(
        token: String,
        fulfillmentStrategy: String = "FULFILLED_BY_BRAND",
    ): IndexedProductOption = IndexedProductOption(
        token = token,
        name = "Option $token",
        sku = null,
        expectedShipDate = null,
        expectedShipWindowDays = null,
        fulfillmentStrategy = fulfillmentStrategy,
    )
}
