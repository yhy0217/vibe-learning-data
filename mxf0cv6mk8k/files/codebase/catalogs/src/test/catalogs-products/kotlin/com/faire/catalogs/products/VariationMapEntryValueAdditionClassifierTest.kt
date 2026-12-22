package com.faire.catalogs.products

import com.faire.catalogs.products.service.VariationMapEntryValueAdditionClassifier
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap.Entry
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap.Entry.Value
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.EntryName
import com.faire.proto.data.ProductVariationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class VariationMapEntryValueAdditionClassifierTest {
    private val current = sizeEntry("S", "M")

    @Test
    fun `adding values at the end or between existing values only adds values`() {
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("S", "M", "L")))
            .isTrue()
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("XS", "S", "L", "M")))
            .isTrue()
    }

    @Test
    fun `an unchanged or reordered entry does not add values`() {
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("S", "M"))).isFalse()
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("M", "S"))).isFalse()
    }

    @Test
    fun `removing or renaming a value is not only adding values`() {
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("S", "L", "XL")))
            .isFalse()
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, sizeEntry("S", "m", "L")))
            .isFalse()
    }

    @Test
    fun `changing the type or an existing value's image is not only adding values`() {
        val retyped = sizeEntry("S", "M", "L").copy(type = ProductVariationType.CUSTOM)
        val reimaged = sizeEntry("S", "M", "L").let { entry ->
            entry.copy(values = entry.values.map { if (it.value == "S") it.copy(imageToken = "i_s".toToken()) else it })
        }

        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, retyped)).isFalse()
        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, reimaged)).isFalse()
    }

    @Test
    fun `a new value with an image still only adds values`() {
        val withImage = sizeEntry("S", "M", "L").let { entry ->
            entry.copy(values = entry.values.map { if (it.value == "L") it.copy(imageToken = "i_l".toToken()) else it })
        }

        assertThat(VariationMapEntryValueAdditionClassifier.onlyAddsValues(current, withImage)).isTrue()
    }

    private fun sizeEntry(vararg values: String): Entry {
        return Entry(
            name = EntryName("Size"),
            type = ProductVariationType.SIZE,
            values = values.map { Value(value = it, imageToken = null) },
        )
    }
}
