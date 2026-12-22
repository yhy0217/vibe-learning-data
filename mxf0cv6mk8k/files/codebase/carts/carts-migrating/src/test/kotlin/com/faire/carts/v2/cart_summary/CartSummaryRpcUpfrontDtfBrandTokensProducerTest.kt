package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CartDutiesTaxesFees
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class CartSummaryRpcUpfrontDtfBrandTokensProducerTest {
    private val producer = CartSummaryRpcUpfrontDtfBrandTokensProducer()

    @Test
    fun `reads the upfront DTF brand tokens off the duties reply`() {
        val brandToken = Token.generate<BRAND>()

        assertThat(
            producer.produce(
                CartDutiesTaxesFees(
                    estimatedByBrand = mapOf(),
                    upfrontDtfBrandTokens = setOf(brandToken),
                    ddpCoveredDutiesBrandTokens = setOf(),
                    upfrontDtfByBrand = mapOf(),
                ),
            ),
        ).containsExactly(brandToken)
    }

    @Test
    fun `is empty when the duties reply has no upfront DTF brands`() {
        assertThat(
            producer.produce(
                CartDutiesTaxesFees(
                    estimatedByBrand = mapOf(),
                    upfrontDtfBrandTokens = setOf(),
                    ddpCoveredDutiesBrandTokens = setOf(),
                    upfrontDtfByBrand = mapOf(),
                ),
            ),
        ).isEmpty()
    }
}
