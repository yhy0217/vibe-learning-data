package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ProductOptionMerger
import com.faire.catalogs.bulk_products.service.key
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOptionMergerTest {
    @Test
    fun `replaces a matched existing option's fields with the parsed option's fields`() {
        val existingOption = ProductOption(
            token = "po_existing_s",
            variations = listOf(ProductVariation(name = "Size", value_ = "S")),
            orderabilityType = IMMEDIATE,
        )
        val parsedOption = ProductOption(
            variations = listOf(ProductVariation(name = "Size", value_ = "S")),
            orderabilityType = PREORDER,
            expectedShipDate = 1_000L,
            expectedShipWindowDays = 7L,
            stopSellingAt = 500L,
        )

        val combined = ProductOptionMerger.combineWithExistingOptions(
            existingOptions = listOf(existingOption),
            parsedOptions = listOf(parsedOption),
        )

        with(combined.single()) {
            assertThat(token).isEqualTo("po_existing_s")
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(1_000L)
            assertThat(expectedShipWindowDays).isEqualTo(7L)
            assertThat(stopSellingAt).isEqualTo(500L)
        }
    }

    @Test
    fun `leaves an existing option untouched when the sheet does not include it`() {
        val untouchedOption = ProductOption(
            token = "po_existing_m",
            variations = listOf(ProductVariation(name = "Size", value_ = "M")),
            orderabilityType = IMMEDIATE,
        )
        val parsedOption = ProductOption(
            variations = listOf(ProductVariation(name = "Size", value_ = "S")),
            orderabilityType = PREORDER,
            expectedShipDate = 1_000L,
        )

        val combined = ProductOptionMerger.combineWithExistingOptions(
            existingOptions = listOf(untouchedOption),
            parsedOptions = listOf(parsedOption),
        )

        assertThat(combined).contains(untouchedOption)
    }

    @Test
    fun `appends a parsed option that does not match any existing option`() {
        val existingOption = ProductOption(
            token = "po_existing_s",
            variations = listOf(ProductVariation(name = "Size", value_ = "S")),
        )
        val newOption = ProductOption(
            variations = listOf(ProductVariation(name = "Size", value_ = "XL")),
            orderabilityType = PREORDER,
            expectedShipDate = 2_000L,
        )

        val combined = ProductOptionMerger.combineWithExistingOptions(
            existingOptions = listOf(existingOption),
            parsedOptions = listOf(existingOption, newOption),
        )

        assertThat(combined).hasSize(2)
        assertThat(combined.last()).isEqualTo(newOption)
    }

    @Test
    fun `keeps each option's orderability independent when combining several options at once`() {
        val existingOptions = listOf(
            ProductOption(token = "po_s", variations = listOf(ProductVariation(name = "Size", value_ = "S")), orderabilityType = IMMEDIATE),
            ProductOption(token = "po_m", variations = listOf(ProductVariation(name = "Size", value_ = "M")), orderabilityType = IMMEDIATE),
            ProductOption(token = "po_l", variations = listOf(ProductVariation(name = "Size", value_ = "L")), orderabilityType = IMMEDIATE),
        )
        val parsedOptions = listOf(
            ProductOption(
                variations = listOf(ProductVariation(name = "Size", value_ = "S")),
                orderabilityType = PREORDER,
                expectedShipDate = 1_000L,
            ),
            ProductOption(
                variations = listOf(ProductVariation(name = "Size", value_ = "L")),
                orderabilityType = PREORDER,
                expectedShipDate = 3_000L,
            ),
        )

        val combined = ProductOptionMerger.combineWithExistingOptions(existingOptions = existingOptions, parsedOptions = parsedOptions)

        assertThat(combined.single { it.key() == "S" }.expectedShipDate).isEqualTo(1_000L)
        assertThat(combined.single { it.key() == "M" }.orderabilityType).isEqualTo(IMMEDIATE)
        assertThat(combined.single { it.key() == "M" }.expectedShipDate).isNull()
        assertThat(combined.single { it.key() == "L" }.expectedShipDate).isEqualTo(3_000L)
    }
}
