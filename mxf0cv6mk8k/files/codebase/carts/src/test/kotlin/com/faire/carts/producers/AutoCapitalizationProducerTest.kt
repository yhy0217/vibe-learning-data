package com.faire.carts.producers

import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartsAutoCapitalizationFactoryDataLoader
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalizationFactory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class AutoCapitalizationProducerTest {
    private val autoCapitalizationFactoryStub = mockk<AutoCapitalizationFactory<CartProductForCartRetrieval, CartsAutoCapitalizationFactoryDataLoader>>()
    private val producer = AutoCapitalizationProducer(autoCapitalizationFactoryStub)

    @Test
    fun `producer returns autoCapitalization object`() {
        val cartRetailer = CartRetailerFixture.create()
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val cartProducts = mapOf(
            productToken1 to CartProductForCartRetrievalFixture.create(token = productToken1),
            productToken2 to CartProductForCartRetrievalFixture.create(token = productToken2),
        )
        val expectedAutoCapitalization = mockk<AutoCapitalization>()

        every {
            autoCapitalizationFactoryStub.computeCapitalization(
                products = cartProducts.values.toSet(),
                retailerToken = cartRetailer.token,
                shouldLoadDescription = false,
            )
        } returns expectedAutoCapitalization

        assertThat(producer.produces(cartRetailer, cartProducts)).isEqualTo(expectedAutoCapitalization)
    }
}
