package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.exclusivity.ExclusivityAgreementRequestSummary
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutRetailerBrandExclusivityBatchProducerTest {
    private val producer = LayoutRetailerBrandExclusivityBatchProducer()

    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()

    @Test
    fun `the active agreement wins over the unsettled one for the same brand`() {
        val active = agreement(brandA, ExclusivityAgreement.State.ACTIVE)
        val unsettled = agreement(brandA, ExclusivityAgreement.State.PROCESSING_PAYMENTS)

        val result = produce(activeAgreements = mapOf(brandA to active), unsettledAgreements = mapOf(brandA to unsettled))

        assertThat(result.getValue(brandA).agreement).isSameAs(active)
    }

    @Test
    fun `carries each brand's state, agreement and pending request from the shared maps`() {
        val unsettled = agreement(brandA, ExclusivityAgreement.State.PROCESSING_PAYMENTS)
        val request = ExclusivityAgreementRequestSummary(brandB, ExclusivityAgreementRequest.State.REQUESTED)

        val result = produce(
            unsettledAgreements = mapOf(brandA to unsettled),
            agreementRequests = mapOf(brandB to request),
            states = mapOf(brandA to State.UNSETTLED_AGREEMENT, brandB to State.REQUESTED),
        )

        assertThat(result).isEqualTo(
            mapOf(
                brandA to LayoutRetailerBrandExclusivity(
                    state = State.UNSETTLED_AGREEMENT,
                    agreement = unsettled,
                    agreementRequest = null,
                ),
                brandB to LayoutRetailerBrandExclusivity(
                    state = State.REQUESTED,
                    agreement = null,
                    agreementRequest = request,
                ),
            ),
        )
    }

    @Test
    fun `returns nothing when exclusivity computation is skipped`() {
        val result = produce(
            states = mapOf(brandA to State.AVAILABLE),
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).isEmpty()
    }

    private fun agreement(brandToken: Token<BRAND>, state: ExclusivityAgreement.State): ExclusivityAgreementSummary {
        return ExclusivityAgreementSummary(
            token = Token.generate(),
            retailerToken = null,
            brandToken = brandToken,
            state = state,
            startAt = DateTime.parse("2026-01-01T00:00:00Z"),
            endAt = DateTime.parse("2027-01-01T00:00:00Z"),
            concludedAt = null,
            previousAgreementToken = null,
            minimumSpendAmountCents = null,
            minimumSpendCurrency = null,
        )
    }

    private fun produce(
        activeAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary> = mapOf(),
        unsettledAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary> = mapOf(),
        agreementRequests: Map<Token<BRAND>, ExclusivityAgreementRequestSummary> = mapOf(),
        states: Map<Token<BRAND>, State> = mapOf(),
        shouldSkipExclusivityComputation: Boolean = false,
    ): Map<Token<BRAND>, LayoutRetailerBrandExclusivity> {
        return producer.produces(
            brandTokens = listOf(brandA, brandB),
            activeAgreements = activeAgreements,
            unsettledAgreements = unsettledAgreements,
            agreementRequests = agreementRequests,
            states = states,
            shouldSkipExclusivityComputation = shouldSkipExclusivityComputation,
        )
    }
}
