package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantBrandMinimumsProducerTest {
    private val minimumsLoader = mockk<RetailerAssistantBrandMinimumsLoader>()
    private val producer = RetailerAssistantBrandMinimumsProducer(minimumsLoader)

    @Test
    fun `returns no minimums without loading them when there is no retailer`() {
        val minimums = producer.produces(
            currency = CurrencyUnit.USD,
            retailer = null,
            returnedBrands = listOf(LayoutBrand(token = "b_brand", active = true)),
        )

        assertThat(minimums).isEmpty()
        verify(exactly = 0) { minimumsLoader.load(any(), any(), any()) }
    }

    @Test
    fun `returns no minimums without loading them when there are no returned brands`() {
        val minimums = producer.produces(
            currency = CurrencyUnit.USD,
            retailer = Retailer(),
            returnedBrands = listOf(),
        )

        assertThat(minimums).isEmpty()
        verify(exactly = 0) { minimumsLoader.load(any(), any(), any()) }
    }
}
