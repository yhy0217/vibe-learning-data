package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.proto.data.ExclusivityAgreementRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/**
 * Locks the pending-state filter and the map contract: only brands with a pending request are keys, so consumers read
 * `[brandToken] != null`, as in the monolith.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ActiveExclusivityAgreementRequestBatchProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: ActiveExclusivityAgreementRequestBatchProducer

    @Inject
    private lateinit var eventBus: TestEventBus

    @ParameterizedTest
    @EnumSource(
        value = ExclusivityAgreementRequest.State::class,
        names = ["REQUESTED", "WAITING_ON_BRAND", "WAITING_ON_RETAILER"],
    )
    fun `a pending request is keyed by its brand`(state: ExclusivityAgreementRequest.State) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(retailerToken = retailerToken, brandToken = brandToken, state = state)

        assertThat(produce(retailerToken = retailerToken, brandTokens = setOf(brandToken)))
            .containsExactly(entry(brandToken, state))
    }

    @Test
    fun `a non-pending request is left out`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.CONFIRMED,
        )

        assertThat(produce(retailerToken = retailerToken, brandTokens = setOf(brandToken)))
            .isEmpty()
    }

    @Test
    fun `a request for a different retailer is left out`() {
        val brandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = Token.generate(),
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(produce(retailerToken = Token.generate(), brandTokens = setOf(brandToken)))
            .isEmpty()
    }

    @Test
    fun `only brands with a pending request are keys`() {
        val retailerToken = Token.generate<RETAILER>()
        val pendingBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = pendingBrandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(
            produce(retailerToken = retailerToken, brandTokens = setOf(pendingBrandToken, otherBrandToken)),
        ).containsExactly(entry(pendingBrandToken, ExclusivityAgreementRequest.State.REQUESTED))
    }

    @Test
    fun `produces an empty map when shouldSkipExclusivityComputation is true`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(
            produce(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                shouldSkipExclusivityComputation = true,
            ),
        ).isEmpty()
    }

    @Test
    fun `produces an empty map for a logged-out session`() {
        assertThat(
            producer.produces(
                brandTokens = setOf(Token.generate()),
                sessionData = FakeLoggedOutSessionData,
                shouldSkipExclusivityComputation = false,
            ),
        ).isEmpty()
    }

    @Test
    fun `produces an empty map for an empty brand token set`() {
        assertThat(produce(retailerToken = Token.generate(), brandTokens = setOf())).isEmpty()
    }

    private fun produce(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        shouldSkipExclusivityComputation: Boolean = false,
    ): Map<Token<BRAND>, ExclusivityAgreementRequest.State> {
        return producer.produces(
            brandTokens = brandTokens,
            sessionData = FakeRetailerSessionData(retailerToken = retailerToken),
            shouldSkipExclusivityComputation = shouldSkipExclusivityComputation,
        ).mapValues { (_, request) -> request.state }
    }

    private fun publishRequest(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreementRequest.State,
        token: Token<EXCLUSIVITY_AGREEMENT_REQUEST> = Token.generate(),
        version: Long = 0L,
    ) {
        eventBus.simulatePublish(
            ExclusivityAgreementRequestEvent(
                token = token,
                version = version,
                retailerToken = retailerToken,
                brandToken = brandToken,
                state = state,
                retailerMessage = null,
            ),
        )
    }
}
