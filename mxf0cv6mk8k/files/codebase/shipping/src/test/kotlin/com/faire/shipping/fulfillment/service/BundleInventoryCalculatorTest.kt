package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BundleInventoryCalculatorTest {
    @Test
    fun `bundle on-hand is limited by the scarcest component`() {
        val components = listOf(
            VendorBundleComponent(quantityPerBundle = 2, onHandQuantity = 10), // 5 bundles
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 3), // 3 bundles
        )

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 1)).isEqualTo(3)
    }

    @Test
    fun `floor division rounds partial bundles down`() {
        val components = listOf(VendorBundleComponent(quantityPerBundle = 3, onHandQuantity = 10))

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 1)).isEqualTo(3)
    }

    @Test
    fun `unit multiplier converts vendor bundle units to Faire units`() {
        val components = listOf(VendorBundleComponent(quantityPerBundle = 2, onHandQuantity = 10)) // 5 bundles

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 6)).isEqualTo(30)
    }

    @Test
    fun `a component with zero on-hand makes the bundle unavailable`() {
        val components = listOf(
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 100),
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 0),
        )

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 5)).isEqualTo(0)
    }

    @Test
    fun `an empty component list yields zero`() {
        assertThat(BundleInventoryCalculator.computeBundleOnHand(listOf(), unitMultiplier = 5)).isEqualTo(0)
    }

    @Test
    fun `a non-positive component quantity yields zero`() {
        val components = listOf(VendorBundleComponent(quantityPerBundle = 0, onHandQuantity = 100))

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 1)).isEqualTo(0)
    }

    @Test
    fun `a negative component on-hand yields zero, never negative`() {
        val components = listOf(
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = -5),
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 100),
        )

        assertThat(BundleInventoryCalculator.computeBundleOnHand(components, unitMultiplier = 6)).isEqualTo(0)
    }
}
