package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.validators.service.PrepackOptionMismatchValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackOptionMismatchValidatorTest {
    @Test
    fun `returns empty list when every option key has a single occurrence`() {
        val keys = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = mapOf("S" to listOf(option(sku = "A")), "M" to listOf(option(sku = "B"))),
            valueExtractor = { it.brandCode },
        )

        assertThat(keys).isEmpty()
    }

    @Test
    fun `returns empty list when all occurrences of a key share the same extracted value`() {
        val keys = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = mapOf("S" to listOf(option(sku = "A"), option(sku = "A"))),
            valueExtractor = { it.brandCode },
        )

        assertThat(keys).isEmpty()
    }

    @Test
    fun `returns keys whose occurrences disagree on the extracted value`() {
        val keys = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = mapOf(
                "S" to listOf(option(sku = "A"), option(sku = "B")),
                "M" to listOf(option(sku = "X"), option(sku = "Y")),
                "L" to listOf(option(sku = "C")),
            ),
            valueExtractor = { it.brandCode },
        )

        assertThat(keys).containsExactlyInAnyOrder("S", "M")
    }

    @Test
    fun `treats null extracted values as absent when comparing`() {
        val keys = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = mapOf("S" to listOf(option(sku = "A"), option(sku = null))),
            valueExtractor = { it.brandCode },
        )

        assertThat(keys).isEmpty()
    }

    @Test
    fun `works with a measurement extractor`() {
        val withWeight1 = option().copy(measurements = Measurements(weight = 1.0))
        val withWeight2 = option().copy(measurements = Measurements(weight = 2.0))
        val noMeasurements = option()

        val keys = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = mapOf(
                "S" to listOf(withWeight1, withWeight2),
                "M" to listOf(withWeight1, withWeight1),
                "L" to listOf(withWeight1, noMeasurements),
            ),
            valueExtractor = { it.measurements?.weight },
        )

        assertThat(keys).containsExactly("S")
    }

    private fun option(sku: String? = null): ProductOption = ProductOption(brandCode = sku)
}
