package com.faire.pdp.producers.suggested_orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.VariationsLabelResolver.resolve
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariationsLabelResolverTest {
    @Test
    fun `names an option by its one variation`() {
        assertThat(resolve(option(size("XS")))).isEqualTo("XS")
    }

    /** The catalog has already sorted the variations the way the brand arranged them. */
    @Test
    fun `runs several variation values together in the order the catalog gives them`() {
        val label = resolve(
            option(
                variation("Colour", "Red", ProductVariationType.COLOR),
                variation("Placement", "Front chest", ProductVariationType.CUSTOM),
                size("XS"),
            ),
        )

        assertThat(label).isEqualTo("Red Front chest XS")
    }

    /**
     * The catalog builds a pack's synthetic option from a member, swapping the size value for the
     * pack's description, so the pack keeps the style it belongs to.
     */
    @Test
    fun `names a prepack's synthetic option by its style and composition`() {
        val label = resolve(
            option(
                variation("Colour", "Red", ProductVariationType.COLOR),
                size("3-2-1; S-L"),
            ),
        )

        assertThat(label).isEqualTo("Red 3-2-1; S-L")
    }

    @Test
    fun `leaves the label empty for the single backing option of a product without variants`() {
        assertThat(resolve(ProductOption())).isEmpty()
    }

    @Test
    fun `skips variations the catalog left without a value`() {
        val label = resolve(
            option(
                variation("Colour", "Red", ProductVariationType.COLOR),
                variation("Placement", "  ", ProductVariationType.CUSTOM),
                size("XS"),
            ),
        )

        assertThat(label).isEqualTo("Red XS")
    }

    private fun option(vararg variations: ProductVariation): ProductOption =
        ProductOption(variations = variations.toList())

    private fun size(value: String): ProductVariation = variation("Size", value, ProductVariationType.SIZE)

    private fun variation(
        name: String,
        value: String,
        type: ProductVariationType,
    ): ProductVariation = ProductVariation(name = name, value_ = value, type = type)
}
