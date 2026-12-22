package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import org.joda.time.DateTime

sealed interface ExclusivityState {
    data object Available : ExclusivityState

    data class Active(
        val commitmentBalanceLeftToSpend: FaireMoney,
        val exclusivityAgreementToken: Token<EXCLUSIVITY_AGREEMENT>,
        val exclusivityAgreementEndAt: DateTime?,
    ) : ExclusivityState

    data class Requested(
        val state: ExclusivityAgreementRequest.State,
        val retailerRequestedCommitmentSpend: FaireMoney,
        val brandCounterOfferCommitmentSpend: FaireMoney?,
    ) : ExclusivityState

    data class Unsettled(
        val commitmentBalanceLeftToSpend: FaireMoney,
        val exclusivityAgreementToken: Token<EXCLUSIVITY_AGREEMENT>,
    ) : ExclusivityState

    data object NotAvailable : ExclusivityState
}

internal fun BrandPageExclusivityInfo.toActiveState(): ExclusivityState.Active {
    return ExclusivityState.Active(
        commitmentBalanceLeftToSpend = commitmentRemaining!!,
        exclusivityAgreementToken = agreementToken!!,
        exclusivityAgreementEndAt = agreementEndAt,
    )
}

internal fun BrandPageExclusivityInfo.toUnsettledState(): ExclusivityState.Unsettled {
    return ExclusivityState.Unsettled(
        commitmentBalanceLeftToSpend = commitmentRemaining!!,
        exclusivityAgreementToken = agreementToken!!,
    )
}

internal fun BrandPageExclusivityInfo.toCardState(): ExclusivityState {
    return when (state) {
        State.AVAILABLE -> ExclusivityState.Available

        State.PENDING,
        State.ACTIVE,
        -> toActiveState()

        State.REQUESTED -> ExclusivityState.Requested(
            state = agreementRequestState!!,
            retailerRequestedCommitmentSpend = retailerMinimumSpendProposal!!,
            brandCounterOfferCommitmentSpend = brandMinimumSpendCounterOffer,
        )

        State.UNSETTLED_AGREEMENT,
        -> toUnsettledState()

        State.BLOCKED,
        State.STATE_UNKNOWN,
        State.NOT_ENABLED,
        State.NOT_AVAILABLE,
        State.ZIPCODE_BLOCKED,
        null,
        -> ExclusivityState.NotAvailable
    }
}
