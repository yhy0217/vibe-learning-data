package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val CART_ITEM_TIMESTAMP = DateTime.parse("2026-01-01T00:00:00Z")

@TagProductArea(ProductArea.CART)
internal class DbCartItemTest {
    private val wireAdapter = mockk<WireAdapter>()

    @Test
    fun `getEvent includes the prepack token for a prepack item`() {
        val prepackToken = Token.generate<PREPACK>()
        val cartItem = cartItem().apply { productCollectionToken = prepackToken }

        assertThat(cartItem.getEvent(wireAdapter).productCollectionToken).isEqualTo(prepackToken)
    }

    @Test
    fun `getEvent leaves the prepack token null for a regular item`() {
        val cartItem = cartItem()

        assertThat(cartItem.getEvent(wireAdapter).productCollectionToken).isNull()
    }

    private fun cartItem(): DbCartItem {
        val dbCart = DbCart().apply {
            token = Token.generate()
            retailerToken = Token.generate()
        }
        return DbCartItem().apply {
            token = Token.generate()
            cart = dbCart
            cartToken = dbCart.token
            brandToken = Token.generate()
            productToken = Token.generate()
            productOptionToken = Token.generate()
            createdAt = CART_ITEM_TIMESTAMP
            updatedAt = CART_ITEM_TIMESTAMP
            addedToCartAt = CART_ITEM_TIMESTAMP
            setQuantityForTesting(1L)
        }
    }
}
