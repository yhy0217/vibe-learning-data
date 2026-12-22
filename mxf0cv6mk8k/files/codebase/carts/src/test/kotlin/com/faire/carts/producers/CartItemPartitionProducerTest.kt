package com.faire.carts.producers

import com.faire.carts.CartItemFixture
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemPartitionProducerTest {
    private val producer = CartItemPartitionProducer()

    @Test
    fun `all items are active when no rule excludes them`() {
        val tokenA = Token.generate<CART_ITEM>()
        val tokenB = Token.generate<CART_ITEM>()
        val items = listOf(
            CartItemFixture.create(token = tokenA),
            CartItemFixture.create(token = tokenB),
        )

        val partition = producer.produces(items, autoRemovedCartItemTokens = setOf())

        assertThat(partition.activeTokens).containsExactlyInAnyOrder(tokenA, tokenB)
        assertThat(partition.savedForLaterTokens).isEmpty()
        assertThat(partition.removedTokens).isEmpty()
    }

    @Test
    fun `saved-for-later items land in the savedForLater bucket`() {
        val activeToken = Token.generate<CART_ITEM>()
        val sflToken = Token.generate<CART_ITEM>()
        val items = listOf(
            CartItemFixture.create(token = activeToken),
            CartItemFixture.create(token = sflToken).copy(savedForLater = true),
        )

        val partition = producer.produces(items, autoRemovedCartItemTokens = setOf())

        assertThat(partition.activeTokens).containsExactly(activeToken)
        assertThat(partition.savedForLaterTokens).containsExactly(sflToken)
        assertThat(partition.removedTokens).isEmpty()
    }

    @Test
    fun `auto-removed items land in the removed bucket even when also saved-for-later`() {
        val activeToken = Token.generate<CART_ITEM>()
        val removedToken = Token.generate<CART_ITEM>()
        val sflAndRemovedToken = Token.generate<CART_ITEM>()
        val items = listOf(
            CartItemFixture.create(token = activeToken),
            CartItemFixture.create(token = removedToken),
            CartItemFixture.create(token = sflAndRemovedToken).copy(savedForLater = true),
        )

        val partition = producer.produces(
            cartItems = items,
            autoRemovedCartItemTokens = setOf(removedToken, sflAndRemovedToken),
        )

        assertThat(partition.activeTokens).containsExactly(activeToken)
        assertThat(partition.savedForLaterTokens).isEmpty()
        assertThat(partition.removedTokens).containsExactlyInAnyOrder(removedToken, sflAndRemovedToken)
    }

    @Test
    fun `empty input produces empty partition`() {
        val partition = producer.produces(cartItems = listOf(), autoRemovedCartItemTokens = setOf())

        assertThat(partition.activeTokens).isEmpty()
        assertThat(partition.savedForLaterTokens).isEmpty()
        assertThat(partition.removedTokens).isEmpty()
    }
}
