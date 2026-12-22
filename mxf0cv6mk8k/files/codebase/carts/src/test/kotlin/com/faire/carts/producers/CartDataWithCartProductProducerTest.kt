package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartDataWithCartProductProducerTest {
    private val producer = CartDataWithCartProductProducer()

    @Test
    fun `lists the lines the partition split off for missing product data`() {
        val withProductData = CartItemWithoutProductFieldsFixture.create()
        val missingProductData = CartItemWithoutProductFieldsFixture.create()

        val cartData = producer.produce(
            requestedShipDates = mapOf(),
            cartItems = listOf(withProductData.cartItem!!),
            brandCarts = listOf(),
            brands = mapOf(),
            products = mapOf(),
            productOptions = mapOf(),
            productDataPartition = ProductDataPartition(
                itemsWithProductData = listOf(withProductData),
                itemsMissingProductData = listOf(missingProductData),
            ),
        )

        assertThat(cartData.itemsMissingProductData).containsExactly(missingProductData.cartItem)
    }
}
