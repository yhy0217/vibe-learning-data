package com.faire.carts.producers

import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartItemWithoutProductFields
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class OpenSizingStyleKeysProducerTest {
    private val openSizingProduct = Token.generate<PRODUCT>()
    private val small = Token.generate<PRODUCT_OPTION>()
    private val medium = Token.generate<PRODUCT_OPTION>()

    private val cartItemGroupKeyFactory = mockk<CartItemGroupKeyFactory>()
    private val producer = OpenSizingStyleKeysProducer(cartItemGroupKeyFactory)

    @Test
    fun `the style name each option carries today is what the factory falls back to`() {
        every { cartItemGroupKeyFactory.styleKeysForRetrieval(any()) } answers { firstArg() }

        val result = produce(
            options = mapOf(
                small to CartProductOptionForCartRetrievalFixture.create(token = small, styleName = "Red"),
                medium to CartProductOptionForCartRetrievalFixture.create(token = medium, styleName = "Blue"),
            ),
        )

        assertThat(result.byProductOptionToken).isEqualTo(mapOf(small to "Red", medium to "Blue"))
    }

    @Test
    fun `every option in the graph run is resolved together, so consumers key the same way`() {
        every { cartItemGroupKeyFactory.styleKeysForRetrieval(any()) } answers {
            firstArg<Map<Token<PRODUCT_OPTION>, String?>>().mapValues { "keyed" }
        }

        val result = produce(
            options = mapOf(
                small to CartProductOptionForCartRetrievalFixture.create(token = small),
                medium to CartProductOptionForCartRetrievalFixture.create(token = medium),
            ),
        )

        assertThat(result.byProductOptionToken).isEqualTo(mapOf(small to "keyed", medium to "keyed"))
    }

    @Test
    fun `an option of a product that is not open sizing is never resolved, so it costs no read`() {
        every { cartItemGroupKeyFactory.styleKeysForRetrieval(any()) } answers { firstArg() }

        val singleSizeProduct = Token.generate<PRODUCT>()
        val singleSizeOption = Token.generate<PRODUCT_OPTION>()

        val result = produce(
            options = mapOf(
                small to CartProductOptionForCartRetrievalFixture.create(token = small, styleName = "Red"),
                singleSizeOption to CartProductOptionForCartRetrievalFixture.create(
                    token = singleSizeOption,
                    styleName = "Mug",
                ),
            ),
            products = mapOf(
                openSizingProduct to CartProductForCartRetrievalFixture.create(
                    token = openSizingProduct,
                    isOpenSizing = true,
                ),
                singleSizeProduct to CartProductForCartRetrievalFixture.create(
                    token = singleSizeProduct,
                    isOpenSizing = false,
                ),
            ),
            cartItems = listOf(
                CartItemWithoutProductFieldsFixture.create(
                    productToken = openSizingProduct,
                    productOptionToken = small,
                ),
                CartItemWithoutProductFieldsFixture.create(
                    productToken = singleSizeProduct,
                    productOptionToken = singleSizeOption,
                ),
            ),
        )

        assertThat(result.byProductOptionToken).isEqualTo(mapOf(small to "Red"))
    }

    private fun produce(
        options: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(
            openSizingProduct to CartProductForCartRetrievalFixture.create(
                token = openSizingProduct,
                isOpenSizing = true,
            ),
        ),
        cartItems: List<CartItemWithoutProductFields> = options.keys.map { productOptionToken ->
            CartItemWithoutProductFieldsFixture.create(
                productToken = openSizingProduct,
                productOptionToken = productOptionToken,
            )
        },
    ): OpenSizingStyleKeys {
        return producer.produces(
            cartItemsWithoutProductFields = cartItems,
            products = products,
            productOptions = options,
        )
    }
}
