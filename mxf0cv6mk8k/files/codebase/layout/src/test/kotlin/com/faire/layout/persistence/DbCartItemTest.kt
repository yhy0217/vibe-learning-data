package com.faire.layout.persistence

import com.faire.carts.CartItemEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class DbCartItemTest {
    @Test
    fun `sync copies a prepack token onto an existing cart item`() {
        val cartItem = DbCartItem()
        val prepackToken = Token.generate<PREPACK>()
        cartItem.sync(event)

        cartItem.sync(event.copy(productCollectionToken = prepackToken))

        assertThat(cartItem.productCollectionToken).isEqualTo(prepackToken)
    }

    @Test
    fun `sync clears the prepack token when the next event has no token`() {
        val cartItem = DbCartItem()
        val prepackToken = Token.generate<PREPACK>()
        cartItem.sync(event.copy(productCollectionToken = prepackToken))
        assertThat(cartItem.productCollectionToken).isEqualTo(prepackToken)

        cartItem.sync(event.copy(version = event.version + 1))

        assertThat(cartItem.productCollectionToken).isNull()
    }

    private val event = CartItemEvent(
        token = Token.generate(),
        version = 1L,
        cartToken = Token.generate(),
        brandToken = Token.generate(),
        retailerToken = Token.generate(),
        productToken = Token.generate(),
        productOptionToken = Token.generate(),
        quantity = 1L,
        price = moneyOf(0L, USD),
        testerPrice = moneyOf(0L, USD),
        includesTester = false,
        checkedOutAt = null,
    )
}
