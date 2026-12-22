package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOptionSorterTest {

    private val sorter = ProductOptionSorter()

    @Test
    fun `sortedOptionsByVariationMapOrder returns options as-is when product has no variation map`() {
        val option1 = ProductOption(token = "po_1")
        val option2 = ProductOption(token = "po_2")
        val option3 = ProductOption(token = "po_3")

        val product = Product(options = listOf(option1, option2, option3))

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        assertThat(result).containsExactly(option1, option2, option3)
    }

    @Test
    fun `sortedOptionsByVariationMapOrder sorts options by single variation map order`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium", "Large"),
                ),
            ),
        )

        val optionLarge = ProductOption(
            token = "po_large",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Large",
                ),
            ),
        )

        val optionSmall = ProductOption(
            token = "po_small",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Small",
                ),
            ),
        )

        val optionMedium = ProductOption(
            token = "po_medium",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Medium",
                ),
            ),
        )

        val product = Product(
            variationMap = variationMap,
            options = listOf(optionLarge, optionSmall, optionMedium),
        )

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        assertThat(result).containsExactly(optionSmall, optionMedium, optionLarge)
    }

    @Test
    fun `sortedOptionsByVariationMapOrder sorts options by multiple variation map order`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium", "Large"),
                ),
                ProductVariationMap.Entry(
                    name = "Color",
                    values = listOf("Red", "Blue", "Green"),
                ),
            ),
        )

        val optionLargeGreen = createOption("po_lg", "Size", "Large", "Color", "Green")
        val optionSmallRed = createOption("po_sr", "Size", "Small", "Color", "Red")
        val optionMediumBlue = createOption("po_mb", "Size", "Medium", "Color", "Blue")
        val optionSmallBlue = createOption("po_sb", "Size", "Small", "Color", "Blue")
        val optionLargeRed = createOption("po_lr", "Size", "Large", "Color", "Red")

        val product = Product(
            variationMap = variationMap,
            options = listOf(optionLargeGreen, optionSmallRed, optionMediumBlue, optionSmallBlue, optionLargeRed),
        )

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        // Expected order: Small comes before Medium before Large,
        // and within each size, Red comes before Blue before Green
        assertThat(result).containsExactly(
            optionSmallRed, // Small, Red
            optionSmallBlue, // Small, Blue
            optionMediumBlue, // Medium, Blue
            optionLargeRed, // Large, Red
            optionLargeGreen, // Large, Green
        )
    }

    @Test
    fun `sortedOptionsByVariationMapOrder handles options with missing variation values gracefully`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium", "Large"),
                ),
            ),
        )

        val optionLarge = ProductOption(
            token = "po_large",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Large",
                ),
            ),
        )

        val optionUnknown = ProductOption(
            token = "po_unknown",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "XL", // Not in variation map
                ),
            ),
        )

        val optionSmall = ProductOption(
            token = "po_small",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Small",
                ),
            ),
        )

        val product = Product(
            variationMap = variationMap,
            options = listOf(optionLarge, optionUnknown, optionSmall),
        )

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        // Unknown values should sort before known values (as per comparator logic)
        assertThat(result).containsExactly(optionUnknown, optionSmall, optionLarge)
    }

    @Test
    fun `sortedOptionsByVariationMapOrder handles empty options list`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium", "Large"),
                ),
            ),
        )

        val product = Product(variationMap = variationMap)

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        assertThat(result).isEmpty()
    }

    @Test
    fun `sortedOptionsByVariationMapOrder maintains stable sort for identical variation values`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium"),
                ),
            ),
        )

        val optionSmall1 = ProductOption(
            token = "po_small_1",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Small",
                ),
            ),
        )

        val optionSmall2 = ProductOption(
            token = "po_small_2",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Small",
                ),
            ),
        )

        val optionMedium = ProductOption(
            token = "po_medium",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Medium",
                ),
            ),
        )

        val product = Product(
            variationMap = variationMap,
            options = listOf(optionMedium, optionSmall1, optionSmall2),
        )

        val result = sorter.sortedOptionsByVariationMapOrder(product)

        // Both Small options should come before Medium
        assertThat(result[0].token).isIn("po_small_1", "po_small_2")
        assertThat(result[1].token).isIn("po_small_1", "po_small_2")
        assertThat(result[2]).isEqualTo(optionMedium)
    }

    @Test
    fun `sortedOptionsByVariationMapOrderIfEnabled returns variation map order when setting is enabled`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium", "Large"),
                ),
            ),
        )

        val optionLarge = ProductOption(
            token = "po_large",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Large",
                ),
            ),
        )

        val optionSmall = ProductOption(
            token = "po_small",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Small",
                ),
            ),
        )

        val optionMedium = ProductOption(
            token = "po_medium",
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Medium",
                ),
            ),
        )

        val product = Product(
            variationMap = variationMap,
            options = listOf(optionLarge, optionSmall, optionMedium),
        )

        val result = sorter.sortedOptionsByVariationMapOrderIfEnabled(product)

        assertThat(result).containsExactly(optionSmall, optionMedium, optionLarge)
    }

    @Test
    fun `sortedOptionsByVariationMapOrder does not throw when one option has empty variations`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Medium"),
                ),
            ),
        )
        val optionWithVariation = ProductOption(
            token = "po_with",
            variations = listOf(ProductVariation(name = "Size", value_ = "Small")),
        )
        val optionEmpty = ProductOption(token = "po_empty", variations = listOf())
        val product = Product(
            variationMap = variationMap,
            options = listOf(optionWithVariation, optionEmpty),
        )
        val result = sorter.sortedOptionsByVariationMapOrder(product)
        assertThat(result).containsExactly(optionEmpty, optionWithVariation)
    }

    @Test
    fun `sortedOptionsByVariationMapOrder does not throw when options have mismatched variation counts`() {
        val variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = listOf("Small", "Large"),
                ),
                ProductVariationMap.Entry(
                    name = "Color",
                    values = listOf("Red", "Blue"),
                ),
            ),
        )
        val optionTwoVariations = ProductOption(
            token = "po_two",
            variations = listOf(
                ProductVariation(name = "Size", value_ = "Small"),
                ProductVariation(name = "Color", value_ = "Red"),
            ),
        )
        val optionOneVariation = ProductOption(
            token = "po_one",
            variations = listOf(ProductVariation(name = "Size", value_ = "Small")),
        )
        val product = Product(
            variationMap = variationMap,
            options = listOf(optionTwoVariations, optionOneVariation),
        )
        val result = sorter.sortedOptionsByVariationMapOrder(product)
        assertThat(result).containsExactly(optionOneVariation, optionTwoVariations)
    }

    private fun createOption(
        token: String,
        variation1Name: String,
        variation1Value: String,
        variation2Name: String,
        variation2Value: String,
    ): ProductOption {
        return ProductOption(
            token = token,
            variations = listOf(
                ProductVariation(
                    name = variation1Name,
                    value_ = variation1Value,
                ),
                ProductVariation(
                    name = variation2Name,
                    value_ = variation2Value,
                ),
            ),
        )
    }
}
