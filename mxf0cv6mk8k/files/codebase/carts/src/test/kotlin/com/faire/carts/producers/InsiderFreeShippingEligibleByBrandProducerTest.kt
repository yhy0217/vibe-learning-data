package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FreeShippingReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InsiderFreeShippingEligibleByBrandProducerTest {
    private val producer = InsiderFreeShippingEligibleByBrandProducer()

    private val insiderBrandToken = "b_insider".toToken<BRAND>()
    private val otherBrandToken = "b_other".toToken<BRAND>()
    private val cartBrands = mapOf(
        insiderBrandToken to CartBrandFixture.create(token = insiderBrandToken),
        otherBrandToken to CartBrandFixture.create(token = otherBrandToken),
    )

    @Test
    fun `keys every cart brand and marks only insider free shipping brands eligible`() {
        val result = producer.produces(
            cartBrands = cartBrands,
            insiderFreeShippingReasons = mapOf(insiderBrandToken to FreeShippingReason.SELECT_FREE_SHIPPING),
        )

        assertThat(result).isEqualTo(mapOf(insiderBrandToken to true, otherBrandToken to false))
    }

    @Test
    fun `marks every cart brand ineligible when no brand has insider free shipping`() {
        val result = producer.produces(cartBrands = cartBrands, insiderFreeShippingReasons = mapOf())

        assertThat(result).isEqualTo(mapOf(insiderBrandToken to false, otherBrandToken to false))
    }
}
