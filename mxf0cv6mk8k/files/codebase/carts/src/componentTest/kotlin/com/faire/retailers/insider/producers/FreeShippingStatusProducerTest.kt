package com.faire.retailers.insider.producers

import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.retailers.free_shipping.FreeShippingChecker
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class FreeShippingStatusProducerTest {
    private val freeShippingChecker = mockk<FreeShippingChecker>()
    private val clock = mockk<Clock>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<Clock>().toInstance(clock)
            bind<FreeShippingChecker>().toInstance(freeShippingChecker)
        }
    }

    @Inject
    private lateinit var producer: FreeShippingStatusProducer

    @Test
    fun `producer returns the expected free shipping statuses`() {
        val cartBrand1 = CartBrandFixture.create()
        val cartBrand2 = CartBrandFixture.create()
        val cartBrands = mapOf(cartBrand1.token to cartBrand1, cartBrand2.token to cartBrand2)
        val promoCodeBrands = cartBrands.values.map { it.toPromoCodeBrand() }
        val cartRetailer = CartRetailerFixture.create()

        val currentTime = 1700000000000L
        every { clock.currentTimeMillis() } returns currentTime

        val expectedResponse = mapOf(
            cartBrand1.token to listOf(
                FreeShippingStatus(
                    reason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
                    expiry = currentTime.toDateTime().plusSeconds(1).millis, // Future expiry
                ),
            ),
            cartBrand2.token to listOf(
                FreeShippingStatus(
                    reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING,
                    expiry = null, // No expiry
                ),
            ),
        )

        every {
            freeShippingChecker.getBrandDependentFreeShippingStatusWithPromoCodeBrands(
                cartRetailer.toPromoCodeRetailer(),
                promoCodeBrands,
            )
        } returns expectedResponse

        val result = producer.produces(cartBrands, cartRetailer)

        assertThat(result).isEqualTo(expectedResponse)
    }

    @Test
    fun `produces returns empty map for empty brands`() {
        val cartRetailer = CartRetailerFixture.create()

        every {
            freeShippingChecker.getBrandDependentFreeShippingStatusWithPromoCodeBrands(
                cartRetailer.toPromoCodeRetailer(),
                listOf(),
            )
        } returns mapOf()

        assertThat(producer.produces(mapOf(), cartRetailer)).isEmpty()
    }
}
