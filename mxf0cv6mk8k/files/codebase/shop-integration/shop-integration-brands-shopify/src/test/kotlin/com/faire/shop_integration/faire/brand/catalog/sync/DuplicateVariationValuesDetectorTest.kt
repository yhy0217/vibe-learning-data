package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariationMap
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class DuplicateVariationValuesDetectorTest {

    @Test
    fun `returns null when variationMap is null`() {
        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(null)).isNull()
    }

    @Test
    fun `returns null when entries have distinct values`() {
        val variationMap = variationMapOf(entryValuesOf("Color", "Red", "Blue"))

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isNull()
    }

    @Test
    fun `returns the entry when entryValues have a case-only duplicate`() {
        val duplicatedEntry = entryValuesOf("Color", "Red", "red")
        val variationMap = variationMapOf(duplicatedEntry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isEqualTo(duplicatedEntry)
    }

    @Test
    fun `returns the entry when entryValues have a whitespace-only duplicate`() {
        val duplicatedEntry = entryValuesOf("Color", " Red", "Red")
        val variationMap = variationMapOf(duplicatedEntry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isEqualTo(duplicatedEntry)
    }

    @Test
    fun `returns the entry when entryValues is empty and legacy values has a duplicate`() {
        val duplicatedEntry = legacyValuesOf("Color", "Red", "red")
        val variationMap = variationMapOf(duplicatedEntry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isEqualTo(duplicatedEntry)
    }

    @Test
    fun `prefers legacy values over entryValues when both are set and differ`() {
        val entry = ProductVariationMap.Entry(
            name = "Color",
            values = listOf("Red", "red"),
            entryValues = listOf("Red", "Blue").map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
        )
        val variationMap = variationMapOf(entry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isEqualTo(entry)
    }

    @Test
    fun `ignores entryValues with a null value`() {
        val entry = ProductVariationMap.Entry(
            name = "Color",
            entryValues = listOf(
                ProductVariationMap.Entry.Value(value_ = "Red", image = null),
                ProductVariationMap.Entry.Value(value_ = null, image = null),
            ),
        )
        val variationMap = variationMapOf(entry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isNull()
    }

    @Test
    fun `returns the second entry when only the second axis has a duplicate`() {
        val cleanEntry = entryValuesOf("Color", "Red", "Blue")
        val duplicatedEntry = entryValuesOf("Size", "Small", "small")
        val variationMap = variationMapOf(cleanEntry, duplicatedEntry)

        assertThat(DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)).isEqualTo(duplicatedEntry)
    }

    private fun variationMapOf(vararg entries: ProductVariationMap.Entry): ProductVariationMap {
        return ProductVariationMap(entries = entries.toList())
    }

    private fun entryValuesOf(name: String, vararg values: String): ProductVariationMap.Entry {
        return ProductVariationMap.Entry(
            name = name,
            entryValues = values.map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
        )
    }

    private fun legacyValuesOf(name: String, vararg values: String): ProductVariationMap.Entry {
        return ProductVariationMap.Entry(name = name, values = values.toList())
    }
}
