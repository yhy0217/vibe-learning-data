package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.internal_service.InternalProductOption
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ProductOptionVariationsResolverTest {
    @Test
    fun `resolveOrderByName returns empty map for no options`() {
        val orderByName = ProductOptionVariationsResolver.resolveOrderByName(options = listOf())

        assertThat(orderByName).isEmpty()
    }

    @Test
    fun `resolveOrderByName orders variation names by first occurrence within an option`() {
        val option = variationOption(variations = listOf("Color" to "Red", "Size" to "Small"))

        val orderByName = ProductOptionVariationsResolver.resolveOrderByName(options = listOf(option))

        assertThat(orderByName).containsExactly(entry("Color", 0), entry("Size", 1))
    }

    @Test
    fun `resolveOrderByName orders variation names by first occurrence across options`() {
        val redOption = variationOption(variations = listOf("Size" to "Small", "Color" to "Red"))
        val blueOption = variationOption(variations = listOf("Color" to "Blue", "Material" to "Cotton"))

        val orderByName = ProductOptionVariationsResolver.resolveOrderByName(options = listOf(redOption, blueOption))

        assertThat(orderByName).containsExactly(entry("Size", 0), entry("Color", 1), entry("Material", 2))
    }

    @Test
    fun `resolveOrderByName derives order from the options' own variation names, not from any product-level variation map`() {
        val option = variationOption(name = "Rot Klein", variations = listOf("Farbe" to "Rot", "Größe" to "Klein"))

        val orderByName = ProductOptionVariationsResolver.resolveOrderByName(options = listOf(option))

        assertThat(orderByName).containsExactly(entry("Farbe", 0), entry("Größe", 1))
    }

    @Test
    fun `resolveOrderByName skips variations with a null name`() {
        val option = InternalProductOption(
            variations = listOf(
                InternalProductOption.Variation(name = null, value_ = "Red"),
                InternalProductOption.Variation(name = "Size", value_ = "Small"),
            ),
        )

        val orderByName = ProductOptionVariationsResolver.resolveOrderByName(options = listOf(option))

        assertThat(orderByName).containsExactly(entry("Size", 0))
    }

    @Test
    fun `resolveVariations maps each variation to its order from the given map`() {
        val variations = listOf(
            InternalProductOption.Variation(name = "Size", value_ = "Small"),
            InternalProductOption.Variation(name = "Color", value_ = "Red"),
        )
        val orderByName = mapOf("Color" to 0, "Size" to 1)

        val resolved = ProductOptionVariationsResolver.resolveVariations(variations, orderByName)

        assertThat(resolved).containsExactlyInAnyOrder(
            DbFaireBrandProductOptionVariation.ProductOptionVariation(name = "Size", value = "Small", productVariationOrder = 1),
            DbFaireBrandProductOptionVariation.ProductOptionVariation(name = "Color", value = "Red", productVariationOrder = 0),
        )
    }

    @Test
    fun `resolveVariations drops a variation whose name is absent from the order map`() {
        val variations = listOf(
            InternalProductOption.Variation(name = "Color", value_ = "Red"),
            InternalProductOption.Variation(name = "Material", value_ = "Cotton"),
        )
        val orderByName = mapOf("Color" to 0)

        val resolved = ProductOptionVariationsResolver.resolveVariations(variations, orderByName)

        assertThat(resolved).containsExactly(
            DbFaireBrandProductOptionVariation.ProductOptionVariation(name = "Color", value = "Red", productVariationOrder = 0),
        )
    }

    @Test
    fun `resolveVariations drops a variation with a null name or value`() {
        val variations = listOf(
            InternalProductOption.Variation(name = null, value_ = "Red"),
            InternalProductOption.Variation(name = "Size", value_ = null),
            InternalProductOption.Variation(name = "Color", value_ = "Blue"),
        )
        val orderByName = mapOf("Size" to 0, "Color" to 1)

        val resolved = ProductOptionVariationsResolver.resolveVariations(variations, orderByName)

        assertThat(resolved).containsExactly(
            DbFaireBrandProductOptionVariation.ProductOptionVariation(name = "Color", value = "Blue", productVariationOrder = 1),
        )
    }

    @Test
    fun `resolveVariations returns an empty set for no variations`() {
        val resolved = ProductOptionVariationsResolver.resolveVariations(variations = listOf(), orderByName = mapOf())

        assertThat(resolved).isEmpty()
    }

    private fun variationOption(name: String = "Option", variations: List<Pair<String, String>>): InternalProductOption {
        return InternalProductOption(
            name = name,
            variations = variations.map { (variationName, value) ->
                InternalProductOption.Variation(name = variationName, value_ = value)
            },
        )
    }
}
