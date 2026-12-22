package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Endpoint.PRODUCT_DETAIL_PAGE
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.RetailerHasActiveExclusivityBrands
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the PDP exclusivity info text, ported from the monolith's producer of the same name. The monolith reads
 * the agreement end date and remaining commitment spend from `RetailerBrandExclusivityInformation`; here
 * [LayoutExclusivityInfoTextResolver.render] loads them for `ACTIVE` and `PENDING`, and shows no message when the
 * spend is not yet known.
 */
@Singleton
internal class ProductExclusivityMessageProducer @Inject constructor(
    private val layoutExclusivityInfoTextResolver: LayoutExclusivityInfoTextResolver,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        brand: Brand,
        exclusivityStates: Map<Token<BRAND>, State>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
        @RetailerHasActiveExclusivityBrands retailerHasOtherExclusivityAgreement: Boolean,
    ): InformationMessage? {
        val retailerToken = sessionData.retailerToken
        if (shouldSkipExclusivityComputation || retailerToken == null) {
            PdpExclusivityStateMetric.recordSkipped(PRODUCT_DETAIL_PAGE)
            return null
        }

        val state = exclusivityStates[brand.token!!.toToken<BRAND>()]
        PdpExclusivityStateMetric.recordState(PRODUCT_DETAIL_PAGE, state)
        return layoutExclusivityInfoTextResolver.render(
            retailerToken = retailerToken,
            brand = brand,
            state = state,
            hasOtherExclusivityAgreement = retailerHasOtherExclusivityAgreement,
        )
    }
}
