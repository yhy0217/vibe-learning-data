package com.faire.pdp.producers.suggested_orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.SuggestedOrderOptionTitleResolver.resolve
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrderOptionTitleResolverTest {
    @Test
    fun `names an option by its one variation`() {
        assertThat(resolve(option(size("XS")))).isEqualTo("XS")
    }

    @Test
    fun `joins several variation values with a comma in the order the catalog gives them`() {
        val title = resolve(
            option(
                variation("Colour", "Blue", ProductVariationType.COLOR),
                size("Large"),
            ),
        )

        assertThat(title).isEqualTo("Blue, Large")
    }

    @Test
    fun `leaves the title empty for the single backing option of a product without variants`() {
        assertThat(resolve(ProductOption())).isEmpty()
    }

    @Test
    fun `skips variations the catalog left without a value`() {
        val title = resolve(
            option(
                variation("Colour", "Blue", ProductVariationType.COLOR),
                variation("Placement", "  ", ProductVariationType.CUSTOM),
                size("Large"),
            ),
        )

        assertThat(title).isEqualTo("Blue, Large")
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
