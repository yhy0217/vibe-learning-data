package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.exclusivity.ExclusivityAgreementRequestSummary
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreement
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreementRequest
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.product_detail_page.producers.qualifiers.UnsettledExclusivityAgreement
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The fields of the monolith's `RetailerBrandExclusivityInformation` that the brand page reads.
 */
internal data class LayoutRetailerBrandExclusivity(
    val state: State?,
    val agreement: ExclusivityAgreementSummary?,
    val agreementRequest: ExclusivityAgreementRequestSummary?,
)

/**
 * Builds [LayoutRetailerBrandExclusivity] per brand from the same maps the exclusivity state is computed from, as the
 * monolith's `RealRetailerBrandExclusivityInformationBatchProducer` does: the active agreement wins over the unsettled
 * one, and nothing is returned when exclusivity computation is skipped.
 */
@RunOnRequestThread
@Singleton
internal class LayoutRetailerBrandExclusivityBatchProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandTokens: List<Token<BRAND>>,
        @ActiveExclusivityAgreement activeAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary>,
        @UnsettledExclusivityAgreement unsettledAgreements: Map<Token<BRAND>, ExclusivityAgreementSummary>,
        @ActiveExclusivityAgreementRequest agreementRequests: Map<Token<BRAND>, ExclusivityAgreementRequestSummary>,
        states: Map<Token<BRAND>, State>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, LayoutRetailerBrandExclusivity> {
        if (shouldSkipExclusivityComputation) {
            return mapOf()
        }

        return brandTokens.associateWith { brandToken ->
            LayoutRetailerBrandExclusivity(
                state = states[brandToken],
                agreement = activeAgreements[brandToken] ?: unsettledAgreements[brandToken],
                agreementRequest = agreementRequests[brandToken],
            )
        }
    }
}
