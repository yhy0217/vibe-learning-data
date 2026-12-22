package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOffersResolver.RetailerContext
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val RETAILER_PROTO = Retailer(token = RETAILER_TOKEN.id)

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantFreeShippingRetailerContextProducerTest {
    private val resolver = mockk<RetailerAssistantFreeShippingOffersResolver>()
    private val producer = RetailerAssistantFreeShippingRetailerContextProducer(resolver)

    @Test
    fun `skips resolver and returns null when includeBrands is false`() {
        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(includeBrands = false),
            currency = CurrencyUnit.USD,
            retailer = RETAILER_PROTO,
        )

        assertThat(result).isNull()
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [true])
    fun `delegates to resolver when includeBrands is omitted or true`(includeBrands: Boolean?) {
        val expected = mockk<RetailerContext>()
        every { resolver.retailerContext(RETAILER_PROTO, CurrencyUnit.USD) } returns expected

        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(includeBrands = includeBrands),
            currency = CurrencyUnit.USD,
            retailer = RETAILER_PROTO,
        )

        assertThat(result).isSameAs(expected)
    }

    @Test
    fun `returns null without calling resolver when retailer is null`() {
        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            currency = CurrencyUnit.USD,
            retailer = null,
        )

        assertThat(result).isNull()
    }
}
