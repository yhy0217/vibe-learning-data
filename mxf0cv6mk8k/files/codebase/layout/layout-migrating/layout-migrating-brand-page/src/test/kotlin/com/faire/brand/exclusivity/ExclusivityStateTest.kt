package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class ExclusivityStateTest {
    private val agreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
    private val agreementEndAt = DateTime(2030, 1, 1, 0, 0)
    private val commitmentRemaining = FaireMoney(amountCents = 100_00L, currency = "USD")
    private val retailerProposal = FaireMoney(amountCents = 500_00L, currency = "USD")
    private val brandCounterOffer = FaireMoney(amountCents = 700_00L, currency = "USD")

    private val info = BrandPageExclusivityInfo(
        state = null,
        agreementToken = agreementToken,
        agreementEndAt = agreementEndAt,
        agreementRequestState = ExclusivityAgreementRequest.State.WAITING_ON_RETAILER,
        retailerMinimumSpendProposal = retailerProposal,
        brandMinimumSpendCounterOffer = brandCounterOffer,
        commitmentRemaining = commitmentRemaining,
    )

    @Test
    fun `an available viewer is offered an agreement`() {
        assertThat(info.copy(state = State.AVAILABLE).toCardState()).isEqualTo(ExclusivityState.Available)
    }

    @Test
    fun `an active and a pending agreement both build an active card`() {
        val expected = ExclusivityState.Active(
            commitmentBalanceLeftToSpend = commitmentRemaining,
            exclusivityAgreementToken = agreementToken,
            exclusivityAgreementEndAt = agreementEndAt,
        )

        assertThat(info.copy(state = State.ACTIVE).toCardState()).isEqualTo(expected)
        assertThat(info.copy(state = State.PENDING).toCardState()).isEqualTo(expected)
    }

    @Test
    fun `a requested agreement carries the request, the proposal and the counteroffer`() {
        assertThat(info.copy(state = State.REQUESTED).toCardState()).isEqualTo(
            ExclusivityState.Requested(
                state = ExclusivityAgreementRequest.State.WAITING_ON_RETAILER,
                retailerRequestedCommitmentSpend = retailerProposal,
                brandCounterOfferCommitmentSpend = brandCounterOffer,
            ),
        )
    }

    @Test
    fun `a requested agreement does not need a counteroffer`() {
        val state = info.copy(state = State.REQUESTED, brandMinimumSpendCounterOffer = null).toCardState()

        assertThat((state as ExclusivityState.Requested).brandCounterOfferCommitmentSpend).isNull()
    }

    @Test
    fun `an unsettled agreement carries its balance and token`() {
        assertThat(info.copy(state = State.UNSETTLED_AGREEMENT).toCardState()).isEqualTo(
            ExclusivityState.Unsettled(
                commitmentBalanceLeftToSpend = commitmentRemaining,
                exclusivityAgreementToken = agreementToken,
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("statesWithoutAnOffer")
    fun `every other state is not available`(state: State?) {
        assertThat(info.copy(state = state).toCardState()).isEqualTo(ExclusivityState.NotAvailable)
    }

    companion object {
        @JvmStatic
        fun statesWithoutAnOffer(): List<State?> = listOf(
            State.BLOCKED,
            State.NOT_AVAILABLE,
            State.ZIPCODE_BLOCKED,
            State.NOT_ENABLED,
            State.STATE_UNKNOWN,
            null,
        )
    }
}
