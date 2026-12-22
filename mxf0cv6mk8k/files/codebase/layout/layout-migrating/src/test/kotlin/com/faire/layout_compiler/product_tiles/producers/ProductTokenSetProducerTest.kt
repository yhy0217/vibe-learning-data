package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ProductTokenSetProducerTest {
    private val producer = ProductTokenSetProducer()

    @Test
    fun `keeps each product token once in first-appearance order`() {
        val firstProductToken = Token.generate<PRODUCT>()
        val secondProductToken = Token.generate<PRODUCT>()

        val productTokens = producer.produces(listOf(firstProductToken, secondProductToken, firstProductToken))

        assertThat(productTokens).containsExactly(firstProductToken, secondProductToken)
    }
}
