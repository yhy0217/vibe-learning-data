package com.faire.carts.update

import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemShipmentKeyResolverTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var resolver: CartItemShipmentKeyResolver

    @Test
    fun `an in-stock item belongs to the in-stock shipment`() {
        val key = resolver.resolve(isPreorder = false, expectedShipDate = null, expectedShipWindowDays = null, keepsStartedPreorderWindows = false)

        assertThat(key).isEqualTo(BrandCartShipmentKey(isPreorder = false, shipDate = null))
    }

    @Test
    fun `a preorder item belongs to the shipment for its ship date`() {
        val shipDate = clock.currentDateTime().plusDays(30)

        val key = resolver.resolve(isPreorder = true, expectedShipDate = shipDate, expectedShipWindowDays = 14, keepsStartedPreorderWindows = false)

        assertThat(key).isEqualTo(BrandCartShipmentKey(isPreorder = true, shipDate = shipDate.toLocalDate()))
    }

    @Test
    fun `a preorder item whose window has ended belongs to the in-stock shipment`() {
        val key = resolver.resolve(
            isPreorder = true,
            expectedShipDate = clock.currentDateTime().minusDays(30),
            expectedShipWindowDays = 14,
            keepsStartedPreorderWindows = true,
        )

        assertThat(key).isEqualTo(BrandCartShipmentKey(isPreorder = false, shipDate = null))
    }

    @Test
    fun `a started preorder item keeps its shipment when started windows are kept`() {
        val shipDate = clock.currentDateTime().minusDays(5)

        val key = resolver.resolve(
            isPreorder = true,
            expectedShipDate = shipDate,
            expectedShipWindowDays = 30,
            keepsStartedPreorderWindows = true,
        )

        assertThat(key).isEqualTo(BrandCartShipmentKey(isPreorder = true, shipDate = shipDate.toLocalDate()))
    }

    @Test
    fun `a started preorder item belongs to the in-stock shipment when started windows are not kept`() {
        val key = resolver.resolve(
            isPreorder = true,
            expectedShipDate = clock.currentDateTime().minusDays(5),
            expectedShipWindowDays = 30,
            keepsStartedPreorderWindows = false,
        )

        assertThat(key).isEqualTo(BrandCartShipmentKey(isPreorder = false, shipDate = null))
    }
}
