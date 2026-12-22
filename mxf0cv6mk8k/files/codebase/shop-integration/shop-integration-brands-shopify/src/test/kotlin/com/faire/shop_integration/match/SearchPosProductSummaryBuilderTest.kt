package com.faire.shop_integration.match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.match.BrandPosCatalogSearcher.SearchResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionIdAndExternalIdAndNameAndPosLinkId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class SearchPosProductSummaryBuilderTest {

    @Test
    fun `builds summary with resolved image url and variant details`() {
        val optionId = 1L.toId<DbPosProductOption>()
        val imageId = 10L.toId<DbPosImageV2>()
        val productToImport = SearchResult(
            productExternalId = "external-product-1",
            productName = "Product One",
            productOptionIds = optionId.id.toString(),
            productImageId = imageId.id,
        )

        val summary = SearchPosProductSummaryBuilder.build(
            productToImport = productToImport,
            imageUrlById = mapOf(imageId to "https://example.com/image.png"),
            productOptionsById = mapOf(
                optionId to optionProjection(optionId, externalId = "ext-1", name = "Small", sku = "SKU-1"),
            ),
        )

        assertThat(summary.externalId).isEqualTo("external-product-1")
        assertThat(summary.name).isEqualTo("Product One")
        assertThat(summary.imageUrl).isEqualTo("https://example.com/image.png")
        assertThat(summary.variants).containsExactly(
            SearchPosProductVariantSummary(externalId = "ext-1", name = "Small", sku = "SKU-1"),
        )
    }

    @Test
    fun `sorts variants by name regardless of the order of the option ids`() {
        val firstOptionId = 1L.toId<DbPosProductOption>()
        val secondOptionId = 2L.toId<DbPosProductOption>()
        val productToImport = SearchResult(
            productExternalId = "external-product-1",
            productName = "Product One",
            productOptionIds = "${secondOptionId.id},${firstOptionId.id}",
            productImageId = null,
        )

        val summary = SearchPosProductSummaryBuilder.build(
            productToImport = productToImport,
            imageUrlById = mapOf(),
            productOptionsById = mapOf(
                firstOptionId to
                    optionProjection(firstOptionId, externalId = "ext-1", name = "A - Small", sku = "SKU-1"),
                secondOptionId to
                    optionProjection(secondOptionId, externalId = "ext-2", name = "B - Large", sku = "SKU-2"),
            ),
        )

        assertThat(summary.variants.map { it.name }).containsExactly("A - Small", "B - Large")
    }

    @Test
    fun `leaves imageUrl null when the product has no image`() {
        val productToImport = SearchResult(
            productExternalId = "external-product-1",
            productName = "Product One",
            productOptionIds = 1L.toId<DbPosProductOption>().id.toString(),
            productImageId = null,
        )

        val summary = SearchPosProductSummaryBuilder.build(
            productToImport = productToImport,
            imageUrlById = mapOf(10L.toId<DbPosImageV2>() to "https://example.com/unrelated.png"),
            productOptionsById = mapOf(),
        )

        assertThat(summary.imageUrl).isNull()
    }

    @Test
    fun `leaves variant fields null when the option id is not found in the lookup map`() {
        val optionId = 1L.toId<DbPosProductOption>()
        val productToImport = SearchResult(
            productExternalId = "external-product-1",
            productName = "Product One",
            productOptionIds = optionId.id.toString(),
            productImageId = null,
        )

        val summary = SearchPosProductSummaryBuilder.build(
            productToImport = productToImport,
            imageUrlById = mapOf(),
            productOptionsById = mapOf(),
        )

        assertThat(summary.variants).containsExactly(
            SearchPosProductVariantSummary(externalId = null, name = null, sku = null),
        )
    }

    private fun optionProjection(
        id: Id<DbPosProductOption>,
        externalId: String,
        name: String?,
        sku: String?,
    ): PosProductOptionIdAndExternalIdAndNameAndPosLinkId {
        return PosProductOptionIdAndExternalIdAndNameAndPosLinkId(
            id = id,
            externalId = externalId,
            name = name,
            sku = sku,
            posLinkId = 1L.toId<DbPosLink>(),
        )
    }
}
