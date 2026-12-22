package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.ShippingCostAddressFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StateOrProvince
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ResolvedRetailerShipToAddressProducerTest {
    private val producer = ResolvedRetailerShipToAddressProducer()

    @Test
    fun `passes through a resolved ship-to address`() {
        val bestLocation = ShippingCostAddressFixture.create(state = StateOrProvince.USA_CA)
        val resolvedAddress = ShippingCostAddressFixture.create(state = StateOrProvince.USA_NY)
        val cartRetailer = CartRetailerFixture.create(bestLocation = bestLocation)

        val result = producer.produces(
            cartRetailer = cartRetailer,
            retailerShipToAddress = Result.success(RetailerShipToAddress(resolvedAddress)),
        )

        assertThat(result.value).isEqualTo(resolvedAddress)
    }

    @Test
    fun `falls back to retailer best location when address resolution fails`() {
        val bestLocation = ShippingCostAddressFixture.create(state = StateOrProvince.USA_CA)
        val cartRetailer = CartRetailerFixture.create(bestLocation = bestLocation)

        val result = producer.produces(
            cartRetailer = cartRetailer,
            retailerShipToAddress = Result.failure(RuntimeException()),
        )

        assertThat(result.value).isEqualTo(bestLocation)
    }
}
