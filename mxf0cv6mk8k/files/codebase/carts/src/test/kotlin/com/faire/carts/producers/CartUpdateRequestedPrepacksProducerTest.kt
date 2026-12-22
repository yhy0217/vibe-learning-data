package com.faire.carts.producers

import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateRequestedPrepacksProducerTest {
    private val cartProductLoader = mockk<CartProductLoader>()
    private val producer = CartUpdateRequestedPrepacksProducer(cartProductLoader)

    @Test
    fun `loads the prepacks requested through prepack placeholder option tokens`() {
        val prepackToken = Token.generate<PREPACK>()
        val prepack = CartProductCollection(
            token = prepackToken,
            brandToken = null,
            prepackStructure = "",
            isActive = true,
            isSellable = true,
            allItems = listOf(),
            activeItems = listOf(),
        )
        val cartItems = listOf(
            CartItemForUpdate(productOptionToken = prepackToken.id, quantity = 1L),
            CartItemForUpdate(productOptionToken = Token.generate<PRODUCT_OPTION>().id, quantity = 1L),
            CartItemForUpdate(quantity = 1L),
        )
        every { cartProductLoader.loadCartPrePacksByProductCollectionTokens(listOf(prepackToken)) } returns
            mapOf(prepackToken to prepack)

        val result = producer.produces(cartItems)

        assertThat(result).isEqualTo(CartUpdateRequestedPrepacks(prepackByToken = mapOf(prepackToken to prepack)))
    }
}
