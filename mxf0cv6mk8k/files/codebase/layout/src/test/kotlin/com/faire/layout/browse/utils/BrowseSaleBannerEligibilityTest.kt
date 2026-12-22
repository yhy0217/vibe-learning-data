package com.faire.layout.browse.utils

import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderSeed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseSaleBannerEligibilityTest {
    @Test
    fun `is eligible on a non-sale page`() {
        assertThat(BrowseSaleBannerEligibility.isEligible("women", listOf())).isTrue()
    }

    @Test
    fun `is not eligible on the sale page without a flash or warehouse sale carousel`() {
        assertThat(BrowseSaleBannerEligibility.isEligible(SALE, listOf())).isFalse()
    }

    @Test
    fun `is eligible on the sale page with a flash sale carousel`() {
        val flashSale = RecommenderSeed(recommenderClassName = "flash", type = ComponentType.SMALL_FLASH_SALE_CAROUSEL)

        assertThat(BrowseSaleBannerEligibility.isEligible(SALE, listOf(flashSale))).isTrue()
    }

    @Test
    fun `is eligible on the sale page with a warehouse sale carousel`() {
        val warehouseSale = RecommenderSeed(recommenderClassName = "warehouse", type = ComponentType.WAREHOUSE_SALE_CAROUSEL)

        assertThat(BrowseSaleBannerEligibility.isEligible(SALE, listOf(warehouseSale))).isTrue()
    }
}
