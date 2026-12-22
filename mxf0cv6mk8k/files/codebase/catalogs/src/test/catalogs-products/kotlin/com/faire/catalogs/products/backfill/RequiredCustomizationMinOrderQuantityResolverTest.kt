package com.faire.catalogs.products.backfill

import com.faire.catalogs.products.backfill.RequiredCustomizationMinOrderQuantityResolver.ProductMinimums
import com.faire.catalogs.products.backfill.RequiredCustomizationMinOrderQuantityResolver.Resolution
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class RequiredCustomizationMinOrderQuantityResolverTest {
    @Test
    fun `lowers a higher required customization minimum to the product minimum`() {
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(500))).isEqualTo(Resolution.Reconcile(5))
    }

    @Test
    fun `raises a lower required customization minimum to the product minimum`() {
        assertThat(resolve(productMinOrderQuantity = 10, requiredMinimums = listOf(6))).isEqualTo(Resolution.Reconcile(10))
    }

    @Test
    fun `aligns every required customization when only one of them drifted`() {
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(5, 1))).isEqualTo(Resolution.Reconcile(5))
    }

    @Test
    fun `leaves products whose required customizations already match alone`() {
        assertThat(resolve(productMinOrderQuantity = 12, requiredMinimums = listOf(12, 12))).isEqualTo(Resolution.AlreadyConsistent)
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf())).isEqualTo(Resolution.AlreadyConsistent)
    }

    @Test
    fun `zeroes required customization minimums on open sizing products`() {
        assertThat(resolve(productMinOrderQuantity = 0, requiredMinimums = listOf(72), perStyleMinOrderQuantity = 72))
            .isEqualTo(Resolution.Reconcile(0))
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(5, 0), perStyleMinOrderQuantity = 1))
            .isEqualTo(Resolution.Reconcile(0))
    }

    @Test
    fun `leaves open sizing products whose required customization minimums are already zero alone`() {
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(0, 0), perStyleMinOrderQuantity = 1))
            .isEqualTo(Resolution.AlreadyConsistent)
    }

    @Test
    fun `flags a product minimum that is not a multiple of the case size`() {
        assertThat(resolve(productMinOrderQuantity = 10, requiredMinimums = listOf(6), unitMultiplier = 6))
            .isEqualTo(Resolution.NotMultipleOfCaseSize(10))
        assertThat(resolve(productMinOrderQuantity = 12, requiredMinimums = listOf(6), unitMultiplier = 6))
            .isEqualTo(Resolution.Reconcile(12))
    }

    @Test
    fun `ignores a case size of zero or one`() {
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(7), unitMultiplier = 0))
            .isEqualTo(Resolution.Reconcile(5))
        assertThat(resolve(productMinOrderQuantity = 5, requiredMinimums = listOf(7), unitMultiplier = 1))
            .isEqualTo(Resolution.Reconcile(5))
    }

    private fun resolve(
        productMinOrderQuantity: Long,
        requiredMinimums: List<Long>,
        perStyleMinOrderQuantity: Long = 0,
        unitMultiplier: Long = 1,
    ): Resolution = RequiredCustomizationMinOrderQuantityResolver.resolve(
        ProductMinimums(
            productMinOrderQuantity = productMinOrderQuantity,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            unitMultiplier = unitMultiplier,
            requiredCustomizationMinOrderQuantities = requiredMinimums,
        ),
    )
}
