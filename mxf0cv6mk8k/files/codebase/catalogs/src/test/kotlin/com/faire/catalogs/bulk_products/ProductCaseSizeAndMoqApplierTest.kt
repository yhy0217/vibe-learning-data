package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductCaseSizeAndMoqApplier
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCaseSizeAndMoqApplierTest {
    @Test
    fun `set MOQ type to open sizing`() {
        val data = ProductOrOptionData(
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK,
            minOrderQuantity = 6,
            caseQuantity = null,
        )

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(unitMultiplier = 6L, minOrderQuantity = 6L, perStyleMinOrderQuantity = 0L),
            productOrOptionData = data,
            caseQuantity = null,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(0L)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(6L)
        }
    }

    @Test
    fun `set MOQ type to case pack`() {
        val data = ProductOrOptionData(
            minOrderQuantityType = MinOrderQuantityType.CASE_PACK,
            minOrderQuantity = 6,
            caseQuantity = 6,
        )

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(unitMultiplier = 1L, minOrderQuantity = 0L, perStyleMinOrderQuantity = 6L),
            productOrOptionData = data,
            caseQuantity = 6L,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(6L)
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(0L)
        }
    }

    @Test
    fun `open sizing with unit multiplier 1`() {
        val data = ProductOrOptionData(
            minOrderQuantityType = MinOrderQuantityType.OPEN_PACK,
            minOrderQuantity = 6,
            caseQuantity = 1,
        )

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(),
            productOrOptionData = data,
            caseQuantity = 1L,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(0L)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(6L)
        }
    }

    @Test
    fun `null MOQ type leaves product unchanged`() {
        val original = Product(unitMultiplier = 4L, minOrderQuantity = 8L, perStyleMinOrderQuantity = 2L)

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = original,
            productOrOptionData = ProductOrOptionData(minOrderQuantityType = null),
            caseQuantity = 6L,
        )

        assertThat(updated).isEqualTo(original)
    }

    @Test
    fun `selling method open sizing sets per-style MOQ`() {
        val data = ProductOrOptionData(minOrderQuantity = 6, caseQuantity = 1)
        data.setSellingMethod(SellingMethod.OPEN_SIZING)

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(),
            productOrOptionData = data,
            caseQuantity = 1L,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(0L)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(6L)
        }
    }

    @Test
    fun `selling method by the case sets unit multiplier from case quantity`() {
        val data = ProductOrOptionData(minOrderQuantity = 10, caseQuantity = 10)
        data.setSellingMethod(SellingMethod.BY_THE_CASE)

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(),
            productOrOptionData = data,
            caseQuantity = 10L,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(10L)
            assertThat(unitMultiplier).isEqualTo(10L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(0L)
        }
    }

    @Test
    fun `selling method by the item forces unit multiplier 1`() {
        val data = ProductOrOptionData(minOrderQuantity = 3, caseQuantity = 1)
        data.setSellingMethod(SellingMethod.BY_THE_ITEM)

        val updated = ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
            product = Product(unitMultiplier = 6L),
            productOrOptionData = data,
            caseQuantity = 1L,
        )

        with(updated) {
            assertThat(minOrderQuantity).isEqualTo(3L)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(0L)
        }
    }
}
