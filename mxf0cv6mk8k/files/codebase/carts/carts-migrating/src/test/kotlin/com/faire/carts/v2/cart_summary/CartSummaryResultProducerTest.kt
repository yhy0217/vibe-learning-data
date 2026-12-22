package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.Disclaimer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryResultProducerTest {

    private val producer = CartSummaryResultProducer()

    private val cartToken = Token.generate<CART>()

    @Test
    fun `produce returns CartSummaryResult with correct values`() {
        val cartSummary = CartSummaryResponseV2.CartSummary()
        val disclaimer = Disclaimer(message = "Test disclaimer")
        val brandCartSummaries = mapOf(
            "brand1" to CartSummaryResponseV2.BrandCartSummary(),
            "brand2" to CartSummaryResponseV2.BrandCartSummary(),
        )
        val brandCarts = listOf(
            BrandCart(
                items = listOf(
                    CartItem(),
                    CartItem(),
                ),
            ),
            BrandCart(
                items = listOf(
                    CartItem(),
                ),
            ),
        )

        val result = producer.produce(
            cartToken = cartToken,
            cartSummary = cartSummary,
            disclaimer = disclaimer,
            brandCartSummaries = brandCartSummaries,
            brandCarts = brandCarts,
        )

        assertThat(result.cartToken).isEqualTo(cartToken)
        assertThat(result.cartSummary).isEqualTo(cartSummary)
        assertThat(result.disclaimer).isEqualTo(disclaimer)
        assertThat(result.brandCartSummaries).isEqualTo(brandCartSummaries)
        assertThat(result.cartItemsCount).isEqualTo(3)
        assertThat(result.brandCartsCount).isEqualTo(2)
    }

    @Test
    fun `produce returns CartSummaryResult with null disclaimer`() {
        val cartSummary = CartSummaryResponseV2.CartSummary()
        val brandCartSummaries = mapOf<String, CartSummaryResponseV2.BrandCartSummary>()
        val brandCarts = listOf<BrandCart>()

        val result = producer.produce(
            cartToken = cartToken,
            cartSummary = cartSummary,
            disclaimer = null,
            brandCartSummaries = brandCartSummaries,
            brandCarts = brandCarts,
        )

        assertThat(result.cartToken).isEqualTo(cartToken)
        assertThat(result.cartSummary).isEqualTo(cartSummary)
        assertThat(result.disclaimer).isNull()
        assertThat(result.brandCartSummaries).isEmpty()
        assertThat(result.cartItemsCount).isEqualTo(0)
        assertThat(result.brandCartsCount).isEqualTo(0)
    }

    @Test
    fun `produce correctly counts items across multiple brand carts`() {
        val cartSummary = CartSummaryResponseV2.CartSummary()
        val brandCarts = listOf(
            BrandCart(
                items = listOf(
                    CartItem(),
                    CartItem(),
                    CartItem(),
                ),
            ),
            BrandCart(
                items = listOf(
                    CartItem(),
                    CartItem(),
                ),
            ),
            BrandCart(
                items = listOf(
                    CartItem(),
                ),
            ),
        )

        val result = producer.produce(
            cartToken = cartToken,
            cartSummary = cartSummary,
            disclaimer = null,
            brandCartSummaries = mapOf(),
            brandCarts = brandCarts,
        )

        assertThat(result.cartItemsCount).isEqualTo(6)
        assertThat(result.brandCartsCount).isEqualTo(3)
    }
}
