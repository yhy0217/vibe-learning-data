package com.faire.brands.producers

import com.faire.carts.CartRetailerFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.RetailerOrderMinimumOverride
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandMinimumsRetailerProducerTest {
    private val producer = BrandMinimumsRetailerProducer()

    @Test
    fun `producer maps CartRetailer to BrandMinimumsRetailer`() {
        val cartRetailer = CartRetailerFixture.create(
            orderMinimumOverrides = listOf(
                RetailerOrderMinimumOverride(
                    brandToken = "b_brand001",
                    brandName = "Brand 1",
                ),
                RetailerOrderMinimumOverride(
                    brandToken = "b_brand002",
                    brandName = "Brand 2",
                ),
            ),
        )

        val result = producer.produces(cartRetailer)

        with(result!!) {
            assertThat(token).isEqualTo(cartRetailer.token)
            assertThat(orderMinimumOverrides).isEqualTo(cartRetailer.orderMinimumOverrides)
            assertThat(country).isEqualTo(cartRetailer.country)
            assertThat(state).isEqualTo(cartRetailer.stateOrProvince)
            assertThat(lastOrderAt).isEqualTo(cartRetailer.lastOrderAt)
        }
    }
}
