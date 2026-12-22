package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.retailers.ProductSellThroughRatesProvider
import com.faire.retailers.SellThroughRate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductSellThroughRateProducerTest {
    private val productSellThroughRatesProvider = mockk<ProductSellThroughRatesProvider>()
    private val sessionData = mockk<SessionData>()
    private val producer = ProductSellThroughRateProducer(
        productSellThroughRatesProvider = productSellThroughRatesProvider,
    )

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `returns null when the session is logged out`() {
        every { sessionData.isLoggedOut } returns true

        assertThat(producer.produces(productToken, sessionData)).isNull()
    }

    @Test
    fun `returns null when the provider has no sell-through rate for the product`() {
        every { sessionData.isLoggedOut } returns false
        every { productSellThroughRatesProvider.get(setOf(productToken)) } returns mapOf()

        assertThat(producer.produces(productToken, sessionData)).isNull()
    }

    @Test
    fun `returns the sell-through rate from the provider when the session is logged in`() {
        val sellThroughRate = SellThroughRate(sellThroughRateBps = 4200L, isHighSellThrough = true)
        every { sessionData.isLoggedOut } returns false
        every { productSellThroughRatesProvider.get(setOf(productToken)) } returns mapOf(productToken to sellThroughRate)

        assertThat(producer.produces(productToken, sessionData)).isEqualTo(sellThroughRate)
    }
}
