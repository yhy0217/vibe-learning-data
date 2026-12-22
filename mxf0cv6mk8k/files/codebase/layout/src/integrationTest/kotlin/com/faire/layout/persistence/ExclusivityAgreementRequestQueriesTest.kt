package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.Transactor
import com.faire.proto.data.ExclusivityAgreementRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityAgreementRequestQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var transactor: Transactor

    @Test
    fun `returns brand tokens with a pending request for the retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(findPendingRequestBrandTokensForRetailer(retailerToken)).containsExactly(brandToken)
    }

    @Test
    fun `excludes requests that are not pending`() {
        val retailerToken = Token.generate<RETAILER>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreementRequest.State.CONFIRMED,
        )

        assertThat(findPendingRequestBrandTokensForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `filters to the requested brand tokens`() {
        val retailerToken = Token.generate<RETAILER>()
        val matchingBrandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = matchingBrandToken,
            state = ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
        )
        publishRequest(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = ExclusivityAgreementRequest.State.WAITING_ON_RETAILER,
        )

        assertThat(
            findPendingRequestBrandTokensForRetailer(retailerToken, setOf(matchingBrandToken)),
        ).containsExactly(matchingBrandToken)
    }

    @Test
    fun `excludes requests for a different retailer`() {
        publishRequest(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(findPendingRequestBrandTokensForRetailer(Token.generate())).isEmpty()
    }

    @Test
    fun `an update event transitions the request out of the pending set`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val requestToken = Token.generate<EXCLUSIVITY_AGREEMENT_REQUEST>()
        publishRequest(
            token = requestToken,
            version = 0L,
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )
        assertThat(findPendingRequestBrandTokensForRetailer(retailerToken)).containsExactly(brandToken)

        publishRequest(
            token = requestToken,
            version = 1L,
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.CONFIRMED,
        )

        assertThat(findPendingRequestBrandTokensForRetailer(retailerToken)).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(
        ExclusivityAgreementRequest.State::class,
        names = ["REQUESTED", "WAITING_ON_BRAND", "WAITING_ON_RETAILER"],
    )
    fun `finds the pending request for the pair in each pending state`(state: ExclusivityAgreementRequest.State) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(retailerToken = retailerToken, brandToken = brandToken, state = state)

        assertThat(findPendingRequest(retailerToken, brandToken)).isEqualTo(state)
    }

    @ParameterizedTest
    @EnumSource(
        ExclusivityAgreementRequest.State::class,
        mode = EnumSource.Mode.EXCLUDE,
        names = ["REQUESTED", "WAITING_ON_BRAND", "WAITING_ON_RETAILER"],
    )
    fun `finds no pending request for the pair in any state that is not pending`(
        state: ExclusivityAgreementRequest.State,
    ) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(retailerToken = retailerToken, brandToken = brandToken, state = state)

        assertThat(findPendingRequest(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `finds no pending request for a different retailer or a different brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishRequest(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.REQUESTED,
        )

        assertThat(findPendingRequest(Token.generate(), brandToken)).isNull()
        assertThat(findPendingRequest(retailerToken, Token.generate())).isNull()
        assertThat(findPendingRequest(retailerToken, brandToken)).isNotNull()
    }

    @Test
    fun `stops finding the pending request once an update event moves it out of the pending states`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val requestToken = Token.generate<EXCLUSIVITY_AGREEMENT_REQUEST>()
        publishRequest(
            token = requestToken,
            version = 0L,
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
        )
        assertThat(findPendingRequest(retailerToken, brandToken)).isNotNull()

        publishRequest(
            token = requestToken,
            version = 1L,
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreementRequest.State.CONFIRMED,
        )

        assertThat(findPendingRequest(retailerToken, brandToken)).isNull()
    }

    private fun findPendingRequest(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): ExclusivityAgreementRequest.State? {
        return transactor.callPrimaryReadOnly { session ->
            ExclusivityAgreementRequestQueries.findPendingRequestStatesForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
            )[brandToken]
        }
    }

    private fun findPendingRequestBrandTokensForRetailer(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            ExclusivityAgreementRequestQueries.findPendingRequestBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            )
        }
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
