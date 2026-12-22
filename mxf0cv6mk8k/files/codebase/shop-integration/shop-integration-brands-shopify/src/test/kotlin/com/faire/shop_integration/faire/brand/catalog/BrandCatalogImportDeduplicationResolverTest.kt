package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportDeduplicationResolverTest {

    @Test
    fun `treats a product as new when none of its options are matched`() {
        val productId = 1L.toId<DbPosProduct>()
        val optionIds = listOf(10L.toId<DbPosProductOption>(), 11L.toId<DbPosProductOption>())
        val allPosOptionIdsByProductId = mapOf(productId to optionIds)

        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = allPosOptionIdsByProductId,
            posOptionIdsByProductId = allPosOptionIdsByProductId,
            matchedPosProductOptionIds = setOf(),
        )

        assertThat(result.newPosProductIds).containsExactly(productId)
        assertThat(result.duplicatedPosProductIds).isEmpty()
        assertThat(result.duplicatedProductVariantsCount).isEqualTo(0)
    }

    @Test
    fun `treats a product as duplicated when every option is already matched`() {
        val productId = 1L.toId<DbPosProduct>()
        val optionIds = listOf(10L.toId<DbPosProductOption>(), 11L.toId<DbPosProductOption>())
        val allPosOptionIdsByProductId = mapOf(productId to optionIds)

        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = allPosOptionIdsByProductId,
            posOptionIdsByProductId = allPosOptionIdsByProductId,
            matchedPosProductOptionIds = optionIds.toSet(),
        )

        assertThat(result.newPosProductIds).isEmpty()
        assertThat(result.duplicatedPosProductIds).containsExactly(productId)
        assertThat(result.duplicatedProductVariantsCount).isEqualTo(2)
    }

    @Test
    fun `treats a product as duplicated when only one of its options is already matched`() {
        val productId = 1L.toId<DbPosProduct>()
        val matchedOptionId = 10L.toId<DbPosProductOption>()
        val unmatchedOptionId = 11L.toId<DbPosProductOption>()
        val allPosOptionIdsByProductId = mapOf(productId to listOf(matchedOptionId, unmatchedOptionId))

        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = allPosOptionIdsByProductId,
            posOptionIdsByProductId = allPosOptionIdsByProductId,
            matchedPosProductOptionIds = setOf(matchedOptionId),
        )

        assertThat(result.newPosProductIds).isEmpty()
        assertThat(result.duplicatedPosProductIds).containsExactly(productId)
    }

    @Test
    fun `counts duplicated variants from the selected options, not every option on the product`() {
        val productId = 1L.toId<DbPosProduct>()
        val matchedOptionId = 10L.toId<DbPosProductOption>()
        val unmatchedOptionId = 11L.toId<DbPosProductOption>()
        val allPosOptionIdsByProductId = mapOf(productId to listOf(matchedOptionId, unmatchedOptionId))
        val selectedPosOptionIdsByProductId = mapOf(productId to listOf(unmatchedOptionId))

        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = allPosOptionIdsByProductId,
            posOptionIdsByProductId = selectedPosOptionIdsByProductId,
            matchedPosProductOptionIds = setOf(matchedOptionId),
        )

        assertThat(result.duplicatedPosProductIds).containsExactly(productId)
        assertThat(result.duplicatedProductVariantsCount).isEqualTo(1)
    }

    @Test
    fun `returns new product ids sorted for deterministic ordering`() {
        val higherProductId = 20L.toId<DbPosProduct>()
        val lowerProductId = 10L.toId<DbPosProduct>()
        val allPosOptionIdsByProductId = mapOf(
            higherProductId to listOf(1L.toId<DbPosProductOption>()),
            lowerProductId to listOf(2L.toId<DbPosProductOption>()),
        )

        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = allPosOptionIdsByProductId,
            posOptionIdsByProductId = allPosOptionIdsByProductId,
            matchedPosProductOptionIds = setOf(),
        )

        assertThat(result.newPosProductIds).containsExactly(lowerProductId, higherProductId)
    }

    @Test
    fun `returns empty results when there are no products to import`() {
        val result = BrandCatalogImportDeduplicationResolver.resolve(
            allPosOptionIdsByProductId = mapOf(),
            posOptionIdsByProductId = mapOf(),
            matchedPosProductOptionIds = setOf(),
        )

        assertThat(result.newPosProductIds).isEmpty()
        assertThat(result.duplicatedPosProductIds).isEmpty()
        assertThat(result.duplicatedProductVariantsCount).isEqualTo(0)
    }
}
