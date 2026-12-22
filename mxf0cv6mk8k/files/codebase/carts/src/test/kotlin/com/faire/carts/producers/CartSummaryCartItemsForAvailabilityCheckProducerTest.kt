package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.cartItemToken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryCartItemsForAvailabilityCheckProducerTest {
    private val producer = CartSummaryCartItemsForAvailabilityCheckProducer()

    @Test
    fun `maps positive-quantity items that are not saved for later`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()

        val result = producer.produces(listOf(cartItem))

        with(result.single()) {
            assertThat(cartItemToken).isEqualTo(cartItem.cartItemToken)
            assertThat(prepackToken).isNull()
        }
    }

    @Test
    fun `skips saved-for-later and zero-quantity items`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()
        val savedForLaterItem = CartItemWithoutProductFieldsFixture.create(savedForLater = true)
        val autoRemovedItem = CartItemWithoutProductFieldsFixture.create(quantity = 0L)

        val result = producer.produces(listOf(cartItem, savedForLaterItem, autoRemovedItem))

        assertThat(result.map { it.cartItemToken }).containsExactly(cartItem.cartItemToken)
    }

    @Test
    fun `carries the prepack token of prepack items`() {
        val prepackToken = Token.generate<PREPACK>()
        val prepackItem = CartItemWithoutProductFieldsFixture.create(productCollectionToken = prepackToken)

        assertThat(producer.produces(listOf(prepackItem)).single().prepackToken).isEqualTo(prepackToken)
    }
}
