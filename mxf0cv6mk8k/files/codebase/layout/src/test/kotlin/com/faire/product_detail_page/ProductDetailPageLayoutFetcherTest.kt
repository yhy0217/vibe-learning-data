package com.faire.product_detail_page

import com.faire.api.ApiException
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.product_detail_page.producers.LayoutProductPageResponseProducerGraph
import com.faire.proto.data.ProductPageResponse
import com.faire.recommendations.activity.UserInteractionLogger
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val EXPECTED_RESPONSE = ProductPageResponse(requestId = "request-id")

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductDetailPageLayoutFetcherTest {
    private val producerGraph = mockk<LayoutProductPageResponseProducerGraph>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val recordedProductTokens = mutableListOf<String>()
    private val userInteractionLogger = mockk<UserInteractionLogger> {
        every { recordProductPageInteraction(any()) } answers {
            recordedProductTokens.add(firstArg())
        }
    }

    private val fetcher = ProductDetailPageLayoutFetcher(
        layoutProductPageResponseProducerGraph = producerGraph,
        userInteractionLogger = userInteractionLogger,
        productPageInteractionLoggingResolver = ProductPageInteractionLoggingResolver(requestInformationProvider),
    )

    @BeforeEach
    fun setUp() {
        every { producerGraph.produce(PRODUCT_TOKEN, any()) } returns EXPECTED_RESPONSE
    }

    @Test
    fun `records product page interaction for mobile requests`() {
        givenRequest(isMobileApp = true)

        val response = fetcher.fetch(PRODUCT_TOKEN)

        assertThat(response).isEqualTo(EXPECTED_RESPONSE)
        assertThat(recordedProductTokens).containsExactly(PRODUCT_TOKEN.id)
    }

    @Test
    fun `does not record product page interaction for web requests`() {
        givenRequest(isMobileApp = false)

        val response = fetcher.fetch(PRODUCT_TOKEN)

        assertThat(response).isEqualTo(EXPECTED_RESPONSE)
        assertThat(recordedProductTokens).isEmpty()
    }

    @Test
    fun `does not record product page interaction when request information is out of scope`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val response = fetcher.fetch(PRODUCT_TOKEN)

        assertThat(response).isEqualTo(EXPECTED_RESPONSE)
        assertThat(recordedProductTokens).isEmpty()
    }

    @Test
    fun `does not record product page interaction when producing the response fails`() {
        givenRequest(isMobileApp = true)
        every { producerGraph.produce(PRODUCT_TOKEN, any()) } throws ApiException.notFound("Product not found")

        assertThatThrownBy { fetcher.fetch(PRODUCT_TOKEN) }.isNotFound("Product not found")
        assertThat(recordedProductTokens).isEmpty()
    }

    private fun givenRequest(isMobileApp: Boolean) {
        val requestInformation = mockk<RequestInformation> {
            every { this@mockk.isMobileApp } returns isMobileApp
        }
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }
}
