package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartProductOptionsProducerTest {
    private val cartProductLoaderStub = mockk<CartProductLoader>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CartProductLoader>().toInstance(cartProductLoaderStub)
        }
    }

    @Inject
    private lateinit var cartProductOptionsProducer: CartProductOptionsProducer

    @Test
    fun `produces returns empty map when no cart items exist`() {
        every {
            cartProductLoaderStub.loadCartProductOptionsForRetrieval(setOf(), LocaleKey.ENGLISH)
        } returns mapOf()

        assertThat(cartProductOptionsProducer.produces(LocaleKey.ENGLISH, listOf())).isEmpty()
    }

    @Test
    fun `produces returns single product option when one cart item exists`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val expectedCartProductOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            styleName = "Test Style",
        )
        val cartItems = listOf(CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken))

        every { cartProductLoaderStub.loadCartProductOptionsForRetrieval(setOf(productOptionToken), LocaleKey.ENGLISH) } returns mapOf(
            productOptionToken to expectedCartProductOption,
        )

        val result = cartProductOptionsProducer.produces(LocaleKey.ENGLISH, cartItems)

        assertThat(result).containsExactly(productOptionToken to expectedCartProductOption)
    }

    @Test
    fun `produces returns multiple product options when multiple cart items exist`() {
        val productOptionToken1 = Token.generate<PRODUCT_OPTION>()
        val productOptionToken2 = Token.generate<PRODUCT_OPTION>()
        val expectedCartProductOption1 = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken1,
            styleName = "Style 1",
        )
        val expectedCartProductOption2 = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken2,
            styleName = "Style 2",
        )
        val cartItems = listOf(
            CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken1),
            CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken2),
        )

        every {
            cartProductLoaderStub.loadCartProductOptionsForRetrieval(setOf(productOptionToken1, productOptionToken2), LocaleKey.ENGLISH)
        } returns mapOf(
            productOptionToken1 to expectedCartProductOption1,
            productOptionToken2 to expectedCartProductOption2,
        )

        val result = cartProductOptionsProducer.produces(LocaleKey.ENGLISH, cartItems)

        assertThat(result).containsExactly(
            productOptionToken1 to expectedCartProductOption1,
            productOptionToken2 to expectedCartProductOption2,
        )
    }
}
