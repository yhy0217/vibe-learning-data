package com.faire.product_detail_page.producers

import com.faire.brand.restrictions.InternalBrandTokensProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.layout.exclusivity.ExclusivityAgreementRequestSummary
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreement
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreementRequest
import com.faire.product_detail_page.producers.qualifiers.BlockedByExclusivityAgreementsInArea
import com.faire.product_detail_page.producers.qualifiers.BrandActiveState
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedByAgreementsWithinPaymentPeriod
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedByExclusivityCreditBalance
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailer
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailerZipcode
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCanceledExclusivityAgreements
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCompletedPaymentForBrandOrder
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.product_detail_page.producers.qualifiers.UnsettledExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreement.State.ACTIVE
import com.faire.proto.data.ExclusivityMinimum
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves each brand's exclusivity availability state, the terminal node of the PDP exclusivity graph.
 *
 * A literal port of the monolith's `RealExclusivityAgreementStateBatchProducer`: the cascade below is its `when`
 * branch for branch, in the same order, and the two short-circuits are unchanged. Every input has a Layout
 * producer carrying the monolith's qualifier, so the graph edges line up name for name.
 *
 * The three agreement and request inputs carry [ExclusivityAgreementSummary] and [ExclusivityAgreementRequestSummary]
 * where the monolith carries protos. Each holds only the brands that have one, so the presence checks are the
 * monolith's lines unchanged.
 */
@RunOnRequestThread
@Singleton
internal class ExclusivityAgreementStateBatchProducer @Inject constructor(
    private val exclusivityAccessService: ExclusivityAccessService,
    private val internalBrandTokensProvider: InternalBrandTokensProvider,
) : Producer {
    @Produces
    fun produces(
        @ActiveExclusivityAgreement activeAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary>,
        @UnsettledExclusivityAgreement unsettledAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary>,
        @ActiveExclusivityAgreementRequest agreementRequests: Map<Token<BRAND>, ExclusivityAgreementRequestSummary>,
        brandExclusivityMinimums: Map<Token<BRAND>, ExclusivityMinimum>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
        sessionData: SessionData,
        retailer: Retailer?,
        @RetailerHasCanceledExclusivityAgreements retailerHasCanceledExclusivityAgreements: Map<Token<BRAND>, Boolean>,
        @BlockedByExclusivityAgreementsInArea blockedByExclusivityAgreementsInArea: Map<Token<BRAND>, Boolean>,
        @BrandRestrictedForRetailerZipcode brandRestrictedByRetailerZipcode: Map<Token<BRAND>, Boolean>,
        @BrandRestrictedForRetailer brandRestrictedByRetailerState: Map<Token<BRAND>, Boolean>,
        @BrandRestrictedByExclusivityCreditBalance brandRestrictedByExclusivityCreditBalance: Map<Token<BRAND>, Boolean>,
        @BrandRestrictedByAgreementsWithinPaymentPeriod brandRestrictedByAgreementsWithinPaymentPeriod:
        Map<Token<BRAND>, Boolean>,
        @RetailerHasCompletedPaymentForBrandOrder retailerHasCompletedPaymentForBrandOrder: Boolean,
        @BrandActiveState brandActiveStates: Map<Token<BRAND>, Boolean>,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, State> {
        if (shouldSkipExclusivityComputation || retailer == null) {
            return mapOf()
        }

        val isOnlineOnly =
            retailer.businessCategory == Retailer.BusinessCategory.ONLINE_ONLY || retailer.socialSeller == true
        val hasReplicatedEligibilityFlags = retailer.blockedFromExclusivity != null && retailer.bankrupted != null

        val notEligibleForExclusivityByBrandToken by lazy {
            brandTokens.associateWith { brandToken ->
                !hasReplicatedEligibilityFlags
                    || exclusivityAccessService.isRetailerNotEligibleForExclusivityWithBrand(
                        sessionData,
                        true,
                        retailer,
                        retailerHasCanceledExclusivityAgreements[brandToken] == true,
                        retailerHasCompletedPaymentForBrandOrder,
                        unsettledAgreements.isNotEmpty(),
                    )
            }
        }

        val internalBrandTokens = internalBrandTokensProvider.get()

        return brandTokens.associateWith { brandToken ->
            when {
                !isOnlineOnly && blockedByExclusivityAgreementsInArea[brandToken] == true -> State.BLOCKED

                !isOnlineOnly && brandRestrictedByRetailerZipcode[brandToken] == true -> State.ZIPCODE_BLOCKED

                unsettledAgreements[brandToken] != null -> State.UNSETTLED_AGREEMENT

                activeAgreements[brandToken] != null -> {
                    if (activeAgreements.getValue(brandToken).state == ACTIVE) State.ACTIVE else State.PENDING
                }

                agreementRequests[brandToken] != null -> State.REQUESTED

                brandRestrictedByRetailerState[brandToken] == true
                    || brandRestrictedByExclusivityCreditBalance[brandToken] == true
                    || brandRestrictedByAgreementsWithinPaymentPeriod[brandToken] == true
                    || notEligibleForExclusivityByBrandToken[brandToken] == true
                    || brandToken in internalBrandTokens
                    || brandActiveStates[brandToken] != true -> State.NOT_AVAILABLE

                hasExclusivityEnabled(brandExclusivityMinimums[brandToken]) -> State.AVAILABLE

                else -> State.NOT_AVAILABLE
            }
        }
    }

    private fun hasExclusivityEnabled(brandExclusivityMinimum: ExclusivityMinimum?): Boolean {
        return brandExclusivityMinimum?.brandExclusivityEnabled != false
    }
}
