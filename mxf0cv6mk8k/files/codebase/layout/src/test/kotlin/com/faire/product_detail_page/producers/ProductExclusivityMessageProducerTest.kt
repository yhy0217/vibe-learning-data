package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.SessionData
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Endpoint.PRODUCT_DETAIL_PAGE
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Labels
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val BRAND_NAME = "b_name"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductExclusivityMessageProducerTest {
    private val layoutExclusivityInfoTextResolver = mockk<LayoutExclusivityInfoTextResolver>()
    private val producer = ProductExclusivityMessageProducer(layoutExclusivityInfoTextResolver)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, name = BRAND_NAME)
    private val sessionData = mockk<SessionData>()

    @BeforeEach
    fun setUp() {
        every { sessionData.retailerToken } returns retailerToken
    }

    @Test
    fun `renders the state of the page's brand`() {
        val message = InformationMessage(type = InformationMessage.Type.EXCLUSIVITY_AVAILABLE)
        every {
            layoutExclusivityInfoTextResolver.render(
                retailerToken = retailerToken,
                brand = brand,
                state = State.AVAILABLE,
                hasOtherExclusivityAgreement = true,
            )
        } returns message

        val result = producer.produces(
            sessionData = sessionData,
            brand = brand,
            exclusivityStates = mapOf(brandToken to State.AVAILABLE, Token.generate<BRAND>() to State.ACTIVE),
            shouldSkipExclusivityComputation = false,
            retailerHasOtherExclusivityAgreement = true,
        )

        assertThat(result).isEqualTo(message)
        assertStateMetric("available")
    }

    @Test
    fun `produces nothing when exclusivity computation is skipped`() {
        val result = producer.produces(
            sessionData = sessionData,
            brand = brand,
            exclusivityStates = mapOf(brandToken to State.AVAILABLE),
            shouldSkipExclusivityComputation = true,
            retailerHasOtherExclusivityAgreement = false,
        )

        assertThat(result).isNull()
        assertStateMetric("skipped")
    }

    @Test
    fun `produces nothing for a session with no retailer`() {
        every { sessionData.retailerToken } returns null

        val result = producer.produces(
            sessionData = sessionData,
            brand = brand,
            exclusivityStates = mapOf(brandToken to State.AVAILABLE),
            shouldSkipExclusivityComputation = false,
            retailerHasOtherExclusivityAgreement = false,
        )

        assertThat(result).isNull()
        assertStateMetric("skipped")
    }

    @Test
    fun `records none when the page brand has no computed state`() {
        every {
            layoutExclusivityInfoTextResolver.render(retailerToken, brand, null, false)
        } returns null

        producer.produces(
            sessionData = sessionData,
            brand = brand,
            exclusivityStates = mapOf(),
            shouldSkipExclusivityComputation = false,
            retailerHasOtherExclusivityAgreement = false,
        )

        assertStateMetric("none")
    }

    private fun assertStateMetric(state: String) {
        assertThatMetric(PdpExclusivityStateMetric)
            .withLabels(Labels.ENDPOINT withValue PRODUCT_DETAIL_PAGE, Labels.STATE withValue state)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }
}
