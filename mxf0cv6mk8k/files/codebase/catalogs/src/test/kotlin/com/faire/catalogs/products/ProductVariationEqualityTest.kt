package com.faire.catalogs.products

import com.faire.catalogs.products.ProductOptionEvent.ProductVariation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.ProductVariationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * [ProductVariation] identifies a variation within a product option by [ProductVariation.name] and
 * [ProductVariation.value] alone. Consumers reconcile their replicated variation rows by rebuilding a
 * [ProductVariation] from the two fields they store and using it as the identity key, so widening equality to
 * the catalogs-resolved fields makes every key comparison fail and turns each event into a full delete and
 * recreate of the option's variations.
 *
 * These tests pin that contract against a regenerated data class or a newly added field.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductVariationEqualityTest {
    private val withoutResolvedFields = ProductVariation(
        name = "color",
        value = "red",
    )

    private val withResolvedFields = ProductVariation(
        name = "color",
        value = "red",
        type = ProductVariationType.COLOR,
        nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        valueLocalizableStringId = LocalizableStringIdentifier.generate(),
    )

    @Test
    fun `variations differing only in the catalogs-resolved fields are equal`() {
        assertThat(withResolvedFields).isEqualTo(withoutResolvedFields)
        assertThat(withoutResolvedFields).isEqualTo(withResolvedFields)
    }

    @Test
    fun `variations differing only in the catalogs-resolved fields share a hashCode`() {
        assertThat(withResolvedFields.hashCode()).isEqualTo(withoutResolvedFields.hashCode())
    }

    @Test
    fun `sets of variations differing only in the catalogs-resolved fields are equal`() {
        val sizeWithResolvedFields = ProductVariation(
            name = "size",
            value = "small",
            type = ProductVariationType.SIZE,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val sizeWithoutResolvedFields = ProductVariation(
            name = "size",
            value = "small",
        )

        assertThat(setOf(withResolvedFields, sizeWithResolvedFields))
            .isEqualTo(setOf(withoutResolvedFields, sizeWithoutResolvedFields))
    }

    @Test
    fun `a variation looks up an entry keyed by an instance carrying the catalogs-resolved fields`() {
        val variationsByIdentity = mapOf(withResolvedFields to "replicated row")

        assertThat(variationsByIdentity[withoutResolvedFields]).isEqualTo("replicated row")
    }

    @Test
    fun `variations differing in name are not equal`() {
        val differentName = withResolvedFields.copy(name = "material")

        assertThat(withResolvedFields).isNotEqualTo(differentName)
    }

    @Test
    fun `variations differing in value are not equal`() {
        val differentValue = withResolvedFields.copy(value = "blue")

        assertThat(withResolvedFields).isNotEqualTo(differentValue)
    }

    @Test
    fun `copy carries the catalogs-resolved fields even though equality ignores them`() {
        val copied = withResolvedFields.copy(value = "blue")

        assertThat(copied.type).isEqualTo(withResolvedFields.type)
        assertThat(copied.nameLocalizableStringId).isEqualTo(withResolvedFields.nameLocalizableStringId)
        assertThat(copied.valueLocalizableStringId).isEqualTo(withResolvedFields.valueLocalizableStringId)
    }
}
