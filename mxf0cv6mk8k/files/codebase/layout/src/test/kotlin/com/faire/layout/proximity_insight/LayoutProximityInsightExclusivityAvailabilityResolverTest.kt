package com.faire.layout.proximity_insight

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightExclusivityAvailabilityResolverTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns FakeRetailerSessionData(retailerToken = retailerToken)
    }
    private val exclusivityAgreementStateProducerGraph = mockk<ExclusivityAgreementStateProducerGraph>()
    private val resolver = LayoutProximityInsightExclusivityAvailabilityResolver(
        sessionDataProvider = sessionDataProvider,
        exclusivityAgreementStateProducerGraph = exclusivityAgreementStateProducerGraph,
    )

    @Test
    fun `answers true when the state machine resolves the brand to available`() {
        givenState(State.AVAILABLE)

        assertThat(isExclusivityAvailable(retailerToken)).isTrue()
    }

    @Test
    fun `answers false for every other state the state machine resolves`() {
        for (state in State.entries - State.AVAILABLE) {
            givenState(state)

            assertThat(isExclusivityAvailable(retailerToken)).describedAs("state %s", state).isFalse()
        }
    }

    @Test
    fun `answers false when the state machine resolves nothing for the brand`() {
        every { exclusivityAgreementStateProducerGraph.produces(brandToken) } returns mapOf()

        assertThat(isExclusivityAvailable(retailerToken)).isFalse()
    }

    @Test
    fun `answers false for a retailer other than the session's, without running the state machine`() {
        every { exclusivityAgreementStateProducerGraph.produces(brandToken) } throws
            AssertionError("the state machine must not run for another retailer")

        assertThat(isExclusivityAvailable(Token.generate())).isFalse()
    }

    private fun givenState(state: State) {
        every { exclusivityAgreementStateProducerGraph.produces(brandToken) } returns mapOf(brandToken to state)
    }

    private fun isExclusivityAvailable(viewerToken: Token<RETAILER>): Boolean {
        return resolver.isExclusivityAvailable(retailerToken = viewerToken, brandToken = brandToken)
    }
}
