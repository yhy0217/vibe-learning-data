package com.faire.carts.producers

import com.faire.carts.CartProductForCartUpdateFixture
import com.faire.carts.CartProductOptionForCartUpdateFixture
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateProductDataProducerTest {
    private val cartProductLoader = mockk<CartProductLoader>()
    private val producer = CartUpdateProductDataProducer(cartProductLoader)

    @Test
    fun `loads the requested options and the products they belong to`() {
        val productToken = Token.generate<PRODUCT>()
        val firstOption = CartProductOptionForCartUpdateFixture.create(productToken = productToken)
        val secondOption = CartProductOptionForCartUpdateFixture.create(productToken = productToken)
        val product = CartProductForCartUpdateFixture.create(token = productToken)
        val cartItems = listOf(
            UpdateRequestCartItem(productOptionToken = firstOption.token, quantity = 1L),
            UpdateRequestCartItem(productOptionToken = secondOption.token, quantity = 0L),
        )
        every {
            cartProductLoader.loadCartProductOptionsForUpdate(listOf(firstOption.token, secondOption.token), LocaleKey.FRENCH)
        } returns mapOf(firstOption.token to firstOption, secondOption.token to secondOption)
        every {
            cartProductLoader.loadCartProductsForUpdate(listOf(productToken, productToken), LocaleKey.FRENCH)
        } returns mapOf(productToken to product)

        val result = producer.produces(LocaleKey.FRENCH, cartItems)

        assertThat(result).isEqualTo(
            CartUpdateProductData(
                productOptionTokenToProductOption = mapOf(firstOption.token to firstOption, secondOption.token to secondOption),
                productTokenToProduct = mapOf(productToken to product),
            ),
        )
    }

    @Test
    fun `loads products only for options the catalog returned`() {
        val missingOptionToken = Token.generate<PRODUCT_OPTION>()
        every {
            cartProductLoader.loadCartProductOptionsForUpdate(listOf(missingOptionToken), LocaleKey.ENGLISH)
        } returns mapOf()
        every { cartProductLoader.loadCartProductsForUpdate(listOf(), LocaleKey.ENGLISH) } returns mapOf()

        val result = producer.produces(
            LocaleKey.ENGLISH,
            listOf(UpdateRequestCartItem(productOptionToken = missingOptionToken, quantity = 1L)),
        )

        assertThat(result.productOptionTokenToProductOption).isEmpty()
        assertThat(result.productTokenToProduct).isEmpty()
    }
}
