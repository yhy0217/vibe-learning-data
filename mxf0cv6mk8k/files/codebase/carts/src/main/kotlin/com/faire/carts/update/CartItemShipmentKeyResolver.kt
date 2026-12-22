package com.faire.carts.update

import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemShipWindow
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartItemShipmentKeyResolver @Inject constructor(
    private val clock: Clock,
    private val brandCartShipmentsCalculator: BrandCartShipmentsCalculator,
) {
    fun resolve(
        isPreorder: Boolean,
        expectedShipDate: DateTime?,
        expectedShipWindowDays: Long?,
        keepsStartedPreorderWindows: Boolean,
    ): BrandCartShipmentKey {
        val expectedShipDateMillis = expectedShipDate?.millis
        return brandCartShipmentsCalculator.shipmentKey(
            isPreorder = isPreorder,
            expectedShipDate = expectedShipDateMillis,
            expectedShipWindowDays = CartItemShipWindow.windowDays(
                isPreorder = isPreorder,
                expectedShipDateMillis = expectedShipDateMillis,
                expectedShipWindowDays = expectedShipWindowDays,
                now = clock.currentDateTime(),
                keepsStartedPreorderWindows = keepsStartedPreorderWindows,
            ),
        )
    }
}
