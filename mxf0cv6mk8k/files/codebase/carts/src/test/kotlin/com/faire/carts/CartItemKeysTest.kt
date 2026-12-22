package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemKeysTest {

    @Test
    fun `the cart item key does not depend on the order of the item customization tokens`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val itemCustomizationTokens = List(3) { Token.generate<ITEM_CUSTOMIZATION>() }

        val key = getCartItemKey(productOptionToken, null, itemCustomizationTokens)

        assertThat(getCartItemKey(productOptionToken, null, itemCustomizationTokens.reversed())).isEqualTo(key)
        assertThat(getCartItemKey(productOptionToken, null, itemCustomizationTokens.shuffled())).isEqualTo(key)
    }

    @Test
    fun `the cart item key tells apart lines with different item customizations`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val sharedToken = Token.generate<ITEM_CUSTOMIZATION>()

        assertThat(getCartItemKey(productOptionToken, null, listOf(sharedToken, Token.generate())))
            .isNotEqualTo(getCartItemKey(productOptionToken, null, listOf(sharedToken, Token.generate())))
    }
}
