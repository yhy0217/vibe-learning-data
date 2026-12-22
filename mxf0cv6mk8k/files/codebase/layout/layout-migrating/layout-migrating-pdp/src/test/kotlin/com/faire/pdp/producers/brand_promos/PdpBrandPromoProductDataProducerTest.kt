package com.faire.pdp.producers.brand_promos

import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpBrandPromoProductDataProducerTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    private val producer = PdpBrandPromoProductDataProducer()

    @Test
    fun `carries the product being viewed, and its tester price for the tester promo`() {
        val testerPrice = moneyOf(5_00L, CurrencyUnit.USD)
        val product = Product(
            token = productToken.id,
            brandToken = brandToken.id,
            testerPrice = testerPrice,
        )

        assertThat(producer.produces(product)).containsExactly(
            ProductData(brandToken = brandToken, productToken = productToken, testerPrice = testerPrice),
        )
    }

    @Test
    fun `carries a product with no tester price`() {
        val product = Product(token = productToken.id, brandToken = brandToken.id)

        assertThat(producer.produces(product)).containsExactly(
            ProductData(brandToken = brandToken, productToken = productToken, testerPrice = null),
        )
    }
}
