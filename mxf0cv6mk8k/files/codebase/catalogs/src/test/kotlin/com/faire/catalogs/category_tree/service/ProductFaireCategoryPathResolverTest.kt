package com.faire.catalogs.category_tree.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class ProductFaireCategoryPathResolverTest {

    @Test
    fun `formatCategoryPath joins names with greater-than separator`() {
        assertThat(
            ProductFaireCategoryPathResolver.formatCategoryPath(
                listOf("Home & Decor", "Candles & Home Fragrance", "Candles"),
            ),
        ).isEqualTo("Home & Decor > Candles & Home Fragrance > Candles")
    }

    @Test
    fun `formatCategoryPath supports paths with more than three levels`() {
        assertThat(
            ProductFaireCategoryPathResolver.formatCategoryPath(
                listOf("Home & Decor", "Candles & Home Fragrance", "Candles", "Scented Candles"),
            ),
        ).isEqualTo("Home & Decor > Candles & Home Fragrance > Candles > Scented Candles")
    }

    @Test
    fun `Resolution formatFaireCategoryPath uses greater-than separator`() {
        val resolution = ProductFaireCategoryPathResolver.Resolution(
            categoryPath = C1ToLeafCategoryInfo(listOf("Food & Drink", "Beverages", "Coffee")),
            taxonomyPathIdentifier = "food_drink|beverages|coffee",
        )

        assertThat(resolution.formatFaireCategoryPath()).isEqualTo("Food & Drink > Beverages > Coffee")
    }
}
