package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryRequestedShipDatesProducerTest {

    private val producer = CartSummaryRequestedShipDatesProducer()

    @Test
    fun `produce handles empty brand carts list`() {
        assertThat(producer.produce(listOf())).isEmpty()
    }

    @Test
    fun `produce returns requested ship dates for brand carts with valid dates`() {
        val brand1Token = Token.generate<BRAND>()
        val brand2Token = Token.generate<BRAND>()
        val shipDate1 = 1234567890L
        val shipDate2 = 9876543210L

        val brandCarts = listOf(
            BrandCart(token = "cart1", brandToken = brand1Token.id, requestedShipDate = shipDate1),
            BrandCart(token = "cart2", brandToken = brand2Token.id, requestedShipDate = shipDate2),
        )

        assertThat(producer.produce(brandCarts)).isEqualTo(
            mapOf(
                brand1Token.id to shipDate1,
                brand2Token.id to shipDate2,
            ),
        )
    }

    @Test
    fun `produce filters out brand carts with null requested ship dates`() {
        val brand1Token = Token.generate<BRAND>()
        val brand2Token = Token.generate<BRAND>()
        val shipDate1 = 1234567890L

        val brandCarts = listOf(
            BrandCart(token = "cart1", brandToken = brand1Token.id, requestedShipDate = shipDate1),
            BrandCart(token = "cart2", brandToken = brand2Token.id, requestedShipDate = null),
        )

        assertThat(producer.produce(brandCarts)).isEqualTo(
            mapOf(brand1Token.id to shipDate1),
        )
    }
}
