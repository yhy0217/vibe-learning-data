package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalProductOption.Variation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class UnchangedVariationUpdateDetectorTest {
    @Test
    fun `is unchanged when every axis has the same value in any order`() {
        val result = UnchangedVariationUpdateDetector.isUnchanged(
            requestedVariations = requested(mapOf("Color" to "Red", "Size" to "S")),
            currentVariations = current(mapOf("Size" to "S", "Color" to "Red")),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `is changed when the option is missing from the Faire product`() {
        val result = UnchangedVariationUpdateDetector.isUnchanged(
            requestedVariations = requested(mapOf("Color" to "Red")),
            currentVariations = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `is changed when a value differs only by case`() {
        val result = UnchangedVariationUpdateDetector.isUnchanged(
            requestedVariations = requested(mapOf("Color" to "red")),
            currentVariations = current(mapOf("Color" to "Red")),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `is changed when the import adds an axis`() {
        val result = UnchangedVariationUpdateDetector.isUnchanged(
            requestedVariations = requested(mapOf("Color" to "Red", "Size" to "S")),
            currentVariations = current(mapOf("Color" to "Red")),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `is changed when the requested variations repeat an axis`() {
        val result = UnchangedVariationUpdateDetector.isUnchanged(
            requestedVariations = requested(mapOf("Color" to "Red")) + requested(mapOf("Color" to "Red")),
            currentVariations = current(mapOf("Color" to "Red")) + current(mapOf("Color" to "Red")),
        )

        assertThat(result).isFalse()
    }

    private fun requested(valuesByName: Map<String, String>): List<ProductVariation> {
        return valuesByName.map { (name, value) -> ProductVariation(name = name, value_ = value) }
    }

    private fun current(valuesByName: Map<String, String>): List<Variation> {
        return valuesByName.map { (name, value) -> Variation(name = name, value_ = value) }
    }
}
