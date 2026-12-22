package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
internal class CartProductsProducerTest {
    private val cartProductLoaderStub = mockk<CartProductLoader>(relaxed = true)

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CartProductLoader>().toInstance(cartProductLoaderStub)
        }
    }

    @Inject
    private lateinit var cartProductsProducer: CartProductsProducer

    @Test
    fun `produces returns empty map when no cart items exist`() {
        assertThat(cartProductsProducer.produces(LocaleKey.ENGLISH, listOf())).isEmpty()
    }

    @Test
    fun `produces returns single product when one cart item exists`() {
        val productToken = Token.generate<PRODUCT>()
        val expectedCartProduct = CartProductForCartRetrievalFixture.create(token = productToken, name = "Test Product")
        val cartItems = listOf(CartItemWithoutProductFieldsFixture.create(productToken = productToken))

        every { cartProductLoaderStub.loadCartProductsForRetrieval(setOf(productToken), LocaleKey.ENGLISH) } returns mapOf(
            productToken to expectedCartProduct,
        )

        assertThat(cartProductsProducer.produces(LocaleKey.ENGLISH, cartItems)).containsExactly(productToken to expectedCartProduct)
    }

    @Test
    fun `produces returns multiple products when multiple cart items exist`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val expectedCartProduct1 = CartProductForCartRetrievalFixture.create(token = productToken1, name = "Product 1")
        val expectedCartProduct2 = CartProductForCartRetrievalFixture.create(token = productToken2, name = "Product 2")
        val cartItems = listOf(
            CartItemWithoutProductFieldsFixture.create(productToken = productToken1),
            CartItemWithoutProductFieldsFixture.create(productToken = productToken2),
        )

        every { cartProductLoaderStub.loadCartProductsForRetrieval(setOf(productToken1, productToken2), LocaleKey.ENGLISH) } returns mapOf(
            productToken1 to expectedCartProduct1,
            productToken2 to expectedCartProduct2,
        )

        assertThat(cartProductsProducer.produces(LocaleKey.ENGLISH, cartItems)).containsExactly(
            productToken1 to expectedCartProduct1,
            productToken2 to expectedCartProduct2,
        )
    }

    @Test
    fun `produces deduplicates product tokens when multiple cart items have same product`() {
        val productToken = Token.generate<PRODUCT>()
        val expectedCartProduct = CartProductForCartRetrievalFixture.create(token = productToken, name = "Shared Product")
        val cartItems = listOf(
            CartItemWithoutProductFieldsFixture.create(productToken = productToken),
            CartItemWithoutProductFieldsFixture.create(productToken = productToken), // Same product, different cart item
        )

        every { cartProductLoaderStub.loadCartProductsForRetrieval(setOf(productToken), LocaleKey.ENGLISH) } returns mapOf(
            productToken to expectedCartProduct,
        )

        assertThat(cartProductsProducer.produces(LocaleKey.ENGLISH, cartItems)).containsExactly(productToken to expectedCartProduct)
    }
}
