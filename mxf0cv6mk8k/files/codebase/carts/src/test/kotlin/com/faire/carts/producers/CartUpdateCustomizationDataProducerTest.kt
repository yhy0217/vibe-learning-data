package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ItemCustomization
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateCustomizationDataProducerTest {
    private val cartProductLoader = mockk<CartProductLoader>()
    private val producer = CartUpdateCustomizationDataProducer(cartProductLoader)

    @Test
    fun `loads the product customizations answered by every requested item`() {
        val firstToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val secondToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val firstCustomization = productCustomization(firstToken)
        val secondCustomization = productCustomization(secondToken)
        val cartItems = listOf(
            cartItem(ItemCustomization(productCustomizationToken = firstToken.id)),
            cartItem(),
            cartItem(ItemCustomization(productCustomizationToken = secondToken.id)),
        )
        every {
            cartProductLoader.loadProductCustomizations(listOf(firstToken, secondToken))
        } returns mapOf(firstToken to firstCustomization, secondToken to secondCustomization)

        val result = producer.produces(cartItems)

        assertThat(result).isEqualTo(
            CartUpdateCustomizationData(
                productCustomizations = mapOf(firstToken to firstCustomization, secondToken to secondCustomization),
            ),
        )
    }

    private fun cartItem(vararg customizations: ItemCustomization): UpdateRequestCartItem = UpdateRequestCartItem(
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        quantity = 1L,
        customizations = customizations.toList(),
    )

    private fun productCustomization(token: Token<PRODUCT_CUSTOMIZATION>): CartProductCustomization = CartProductCustomization(
        brandToken = Token.generate<BRAND>(),
        token = token,
        minOrderQuantity = 1L,
        additionalCharges = listOf(),
        active = true,
        productToken = Token.generate<PRODUCT>(),
        required = false,
        type = null,
        retailerInputMaxChars = null,
        activeAllowedValueTokens = null,
    )
}
