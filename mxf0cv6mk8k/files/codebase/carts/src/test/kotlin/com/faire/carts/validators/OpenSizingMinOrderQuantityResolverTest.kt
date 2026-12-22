package com.faire.carts.validators

import com.faire.carts.v2.CartProductCustomization
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class OpenSizingMinOrderQuantityResolverTest {
    @Test
    fun `uses the per-style minimum when no customization is applied`() {
        assertThat(OpenSizingMinOrderQuantityResolver.resolve(PER_STYLE_MOQ, listOf())).isEqualTo(PER_STYLE_MOQ)
    }

    @Test
    fun `an optional customization minimum above the per-style minimum replaces it`() {
        val applied = listOf(buildCustomization(minOrderQuantity = 12L, required = false))

        assertThat(OpenSizingMinOrderQuantityResolver.resolve(PER_STYLE_MOQ, applied)).isEqualTo(12L)
    }

    @Test
    fun `an optional customization minimum below the per-style minimum replaces it`() {
        val applied = listOf(buildCustomization(minOrderQuantity = 2L, required = false))

        assertThat(OpenSizingMinOrderQuantityResolver.resolve(PER_STYLE_MOQ, applied)).isEqualTo(2L)
    }

    @Test
    fun `required customizations are ignored`() {
        val applied = listOf(buildCustomization(minOrderQuantity = 12L, required = true))

        assertThat(OpenSizingMinOrderQuantityResolver.resolve(PER_STYLE_MOQ, applied)).isEqualTo(PER_STYLE_MOQ)
    }

    @Test
    fun `uses the largest optional customization minimum`() {
        val applied = listOf(
            buildCustomization(minOrderQuantity = 8L, required = false),
            buildCustomization(minOrderQuantity = 12L, required = false),
            buildCustomization(minOrderQuantity = 20L, required = true),
        )

        assertThat(OpenSizingMinOrderQuantityResolver.resolve(PER_STYLE_MOQ, applied)).isEqualTo(12L)
    }

    private fun buildCustomization(minOrderQuantity: Long, required: Boolean): CartProductCustomization {
        return CartProductCustomization(
            brandToken = Token.generate(),
            token = Token.generate(),
            minOrderQuantity = minOrderQuantity,
            additionalCharges = listOf(),
            active = true,
            productToken = Token.generate(),
            required = required,
        )
    }
}

private const val PER_STYLE_MOQ = 6L
