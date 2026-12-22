package com.faire.carts

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.product.ProductOptionVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.ProductVariationType.CUSTOM
import com.faire.proto.data.ProductVariationType.SIZE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UNIT_SEPARATOR = "\u001F"

/**
 * Covers every rule the style key introduces. Unit tests on purpose: the key is a pure function of the
 * replicated variations, so none of these needs a database, a session or a settings framework, and an
 * integration suite would only obscure which rule an assertion is pinning.
 */
@TagProductArea(ProductArea.CART)
internal class StyleKeyDerivationTest {
    @Test
    fun `SIZE variations are excluded, so two sizes of one style share a key`() {
        val small = keyFor(variation("Color", "Red"), variation("Size", "Small", SIZE))
        val medium = keyFor(variation("Color", "Red"), variation("Size", "Medium", SIZE))

        assertThat(small).isEqualTo("Color=Red")
        assertThat(small).isEqualTo(medium)
    }

    @Test
    fun `a differing non-SIZE value produces a different key`() {
        assertThat(keyFor(variation("Color", "Red")))
            .isNotEqualTo(keyFor(variation("Color", "Blue")))
    }

    @Test
    fun `the variation name is part of the key, so Color=Red and Material=Red do not collide`() {
        assertThat(keyFor(variation("Color", "Red"))).isEqualTo("Color=Red")
        assertThat(keyFor(variation("Material", "Red"))).isEqualTo("Material=Red")
    }

    @Test
    fun `the key is independent of variation order and joined on the unit separator`() {
        val forwards = keyFor(variation("Color", "Red"), variation("Material", "Cotton"))
        val backwards = keyFor(variation("Material", "Cotton"), variation("Color", "Red"))

        assertThat(forwards).isEqualTo("Color=Red${UNIT_SEPARATOR}Material=Cotton")
        assertThat(forwards).isEqualTo(backwards)
    }

    @Test
    fun `an option whose only variation is a SIZE has no style attributes, so its key is null`() {
        assertThat(keyFor(variation("Size", "Small", SIZE))).isNull()
    }

    @Test
    fun `an option with no variations has no key`() {
        assertThat(StyleKeyDerivation.candidateKeyFor(listOf())).isNull()
    }

    private fun keyFor(vararg variations: ProductOptionVariation): String? =
        StyleKeyDerivation.candidateKeyFor(variations.toList())

    private fun variation(
        name: String,
        value: String,
        type: ProductVariationType = CUSTOM,
    ): ProductOptionVariation = TestVariation(name = name, value = value, type = type)

    private data class TestVariation(
        override val name: String,
        override val value: String,
        override val type: ProductVariationType,
        override val nameLocalizableStringId: LocalizableStringIdentifier? = null,
        override val valueLocalizableStringId: LocalizableStringIdentifier? = null,
    ) : ProductOptionVariation
}
