package com.faire.brand_page

import com.faire.brand.exclusivity.BrandPageExclusivityGate
import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.layout.exclusivity.LayoutExclusivityCommitmentSpendReader
import com.faire.layout.exclusivity.metrics.BrandPageExclusivityHiddenMetric
import com.faire.layout.exclusivity.metrics.BrandPageExclusivityHiddenMetric.Reason
import com.faire.persistence.QuerySource
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * The viewer's exclusivity relationship with the brand, as the [BrandPageExclusivityInfo] that the shared exclusivity
 * card builder and header tag producer read.
 *
 * In order:
 *  1. No retailer: null.
 *  2. [BrandPageExclusivityGate] is checked before any lookup. Off: null.
 *  3. The state, agreement and pending request come from [LayoutBrandPageExclusivityProducerGraph], which reads each
 *     row once and computes the state from the same rows, as the monolith's exclusivity information graph does. When
 *     the graph returns no state for the brand, the retailer's own eligibility state is returned with every other
 *     field null.
 *  4. Each consumer reads only the fields its state uses.
 *
 * Fields:
 *  - `state`: the graph's state as it is, because the tag and the card treat `PENDING` differently.
 *  - `agreementToken`, `agreementEndAt`: the active agreement, otherwise the unsettled one, otherwise null.
 *  - `agreementRequestState`: the pending request's state, or null.
 *  - `retailerMinimumSpendProposal`, `brandMinimumSpendCounterOffer`: always null until the request spend amounts are
 *    replicated, so a `REQUESTED` state is hidden for now.
 *  - `commitmentRemaining`: what the same agreement still needs to meet its minimum, from
 *    [LayoutExclusivityCommitmentSpendReader]. A retailer session reads it as [QuerySource.RETAILER] (every
 *    uncanceled order, in the retailer's currency); any other session, such as an employee's own retailer, as
 *    [QuerySource.BRAND] (accepted orders only, in the brand's shop currency). Null with no such agreement, or when the
 *    viewer has no currency, as in the monolith.
 *
 * The graph reads the session's retailer, and the header graphs pass the session's retailer as `retailer`, so the two
 * agree.
 *
 * ### Rows the replica does not hold yet
 * The consumers need some fields for some states: `REQUESTED` needs the request's state and the retailer's proposal,
 * and `ACTIVE`, `PENDING` and `UNSETTLED_AGREEMENT` need the agreement and its commitment spend. The request spend
 * amounts are not replicated yet, so the proposal is always missing, the commitment spend cannot be computed while an
 * order in the window, the brand or the retailer is not fully replicated. When a
 * needed field is missing this returns null, so the viewer sees no exclusivity card and no tag. It does not throw,
 * which would fail the whole header, and it does not guess an amount the retailer never proposed. Every hidden view is
 * counted on [BrandPageExclusivityHiddenMetric] by what was missing, so shadow-read diffs from it can be told apart
 * from real ones.
 */
@Singleton
internal class LayoutBrandPageExclusivityInfoProducer @Inject constructor(
    private val brandPageExclusivityGate: BrandPageExclusivityGate,
    private val layoutBrandPageExclusivityProducerGraph: LayoutBrandPageExclusivityProducerGraph,
    private val exclusivityAccessService: ExclusivityAccessService,
    private val exclusivityCommitmentSpendReader: LayoutExclusivityCommitmentSpendReader,
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        retailer: Retailer?,
        @CurrentUser currencyUnit: CurrencyUnit?,
    ): BrandPageExclusivityInfo? {
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null

        if (!brandPageExclusivityGate.isEnabledFor(retailerToken)) {
            return null
        }

        val exclusivity = layoutBrandPageExclusivityProducerGraph.produces(brandToken)[brandToken]
        val state = exclusivity?.state ?: return eligibilityOnlyInfo()

        val agreement = exclusivity.agreement
        val info = BrandPageExclusivityInfo(
            state = state,
            agreementToken = agreement?.token,
            agreementEndAt = agreement?.endAt?.millis?.toDateTime(),
            agreementRequestState = exclusivity.agreementRequest?.state,
            retailerMinimumSpendProposal = null,
            brandMinimumSpendCounterOffer = null,
            commitmentRemaining = agreement?.takeIf { currencyUnit != null }?.let(::findCommitmentRemaining),
        )

        val hiddenReason = info.findHiddenReason()
        if (hiddenReason != null) {
            BrandPageExclusivityHiddenMetric.increment(
                BrandPageExclusivityHiddenMetric.Labels.REASON withValue hiddenReason,
            )
            return null
        }

        return info
    }

    private fun findCommitmentRemaining(agreement: ExclusivityAgreementSummary): FaireMoney? {
        val querySource = if (sessionDataProvider.getOrThrow().isRetailer) QuerySource.RETAILER else QuerySource.BRAND
        return transactor.callReplicaReadOnly { session ->
            exclusivityCommitmentSpendReader.getCommitmentSpend(
                session = session,
                agreement = agreement,
                querySource = querySource,
            )?.commitmentRemaining
        }
    }

    /**
     * The retailer's own eligibility state with every other field null, for a brand the state graph did not return.
     */
    private fun eligibilityOnlyInfo(): BrandPageExclusivityInfo {
        val eligibility = exclusivityAccessService.getRetailerExclusivityEligibilityBySessionData(
            sessionDataProvider.getOrThrow(),
        )
        return BrandPageExclusivityInfo(
            state = eligibility.state,
            agreementToken = null,
            agreementEndAt = null,
            agreementRequestState = null,
            retailerMinimumSpendProposal = null,
            brandMinimumSpendCounterOffer = null,
            commitmentRemaining = null,
        )
    }

    /**
     * Why the shared consumers could not read the fields this state promises, or null when they can. See the class
     * KDoc.
     */
    private fun BrandPageExclusivityInfo.findHiddenReason(): Reason? {
        return when (state) {
            State.REQUESTED -> Reason.MISSING_REQUEST.takeIf {
                agreementRequestState == null || retailerMinimumSpendProposal == null
            }
            State.ACTIVE, State.PENDING, State.UNSETTLED_AGREEMENT -> when {
                agreementToken == null -> Reason.MISSING_AGREEMENT
                commitmentRemaining == null -> Reason.MISSING_COMMITMENT_SPEND
                else -> null
            }
            State.STATE_UNKNOWN,
            State.AVAILABLE,
            State.BLOCKED,
            State.NOT_AVAILABLE,
            State.ZIPCODE_BLOCKED,
            State.NOT_ENABLED,
            null,
            -> null
        }
    }
}
