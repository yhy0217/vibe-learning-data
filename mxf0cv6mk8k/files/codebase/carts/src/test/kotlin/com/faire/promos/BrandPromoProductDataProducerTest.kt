package com.faire.promos

import com.faire.address.GeoConstraints
import com.faire.brand.promos.ProductData
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ProductTesterPrice
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandPromoProductDataProducerTest {
    private val producer = BrandPromoProductDataProducer()

    @Test
    fun `produces returns empty set when no cart products exist`() {
        assertThat(producer.produces(mapOf())).isEmpty()
    }

    @Test
    fun `produces returns multiple ProductData when multiple cart products exist`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val cartProduct1 = CartProductForCartRetrievalFixture.create(
            token = productToken1,
            brandToken = brandToken1,
        )
        val cartProduct2 = CartProductForCartRetrievalFixture.create(
            token = productToken2,
            brandToken = brandToken2,
        )

        val cartProducts = mapOf(
            productToken1 to cartProduct1,
            productToken2 to cartProduct2,
        )

        assertThat(producer.produces(cartProducts)).containsExactly(
            ProductData(brandToken = brandToken1, productToken = productToken1, testerPrice = null),
            ProductData(brandToken = brandToken2, productToken = productToken2, testerPrice = null),
        )
    }

    @Test
    fun `produces includes tester price when product has USA geo constraint tester price`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val testerPrice = moneyOf(1500L, "USD")
        val cartProduct = CartProductForCartRetrievalFixture.create(
            token = productToken,
            brandToken = brandToken,
            testerPrices = listOf(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    testerPrice = testerPrice,
                ),
            ),
        )
        val cartProducts = mapOf(productToken to cartProduct)

        assertThat(producer.produces(cartProducts)).containsExactly(
            ProductData(brandToken = brandToken, productToken = productToken, testerPrice = testerPrice),
        )
    }

    @Test
    fun `produces excludes tester price when product has non-USA geo constraint tester price`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val testerPrice = moneyOf(1500L, "EUR")
        val cartProduct = CartProductForCartRetrievalFixture.create(
            token = productToken,
            brandToken = brandToken,
            testerPrices = listOf(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                    testerPrice = testerPrice,
                ),
            ),
        )
        val cartProducts = mapOf(productToken to cartProduct)

        val result = producer.produces(cartProducts)

        assertThat(result).containsExactly(
            ProductData(brandToken = brandToken, productToken = productToken, testerPrice = null),
        )
    }
}
