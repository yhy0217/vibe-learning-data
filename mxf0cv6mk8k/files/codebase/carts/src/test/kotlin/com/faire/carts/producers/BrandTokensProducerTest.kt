package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandTokensProducerTest {
    private val producer = BrandTokensProducer()

    @Test
    fun `produces returns empty set when no cart brands exist`() {
        assertThat(producer.produces(mapOf())).isEmpty()
    }

    @Test
    fun `produces returns single brand token when one cart brand exists`() {
        val brandToken = Token.generate<BRAND>()
        val cartBrands = mapOf(brandToken to CartBrandFixture.create(token = brandToken))

        assertThat(producer.produces(cartBrands)).containsExactly(brandToken)
    }

    @Test
    fun `produces returns multiple brand tokens when multiple cart brands exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1),
            brandToken2 to CartBrandFixture.create(token = brandToken2),
            brandToken3 to CartBrandFixture.create(token = brandToken3),
        )

        assertThat(producer.produces(cartBrands)).containsExactly(brandToken1, brandToken2, brandToken3)
    }
}
