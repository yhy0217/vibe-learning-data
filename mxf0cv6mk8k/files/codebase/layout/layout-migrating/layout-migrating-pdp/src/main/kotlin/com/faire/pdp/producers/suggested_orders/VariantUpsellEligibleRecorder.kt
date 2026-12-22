package com.faire.pdp.producers.suggested_orders

import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput.VariantUpsellEligibility
import com.faire.proto.data.RecordClientEventRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val VARIANT_UPSELL_ELIGIBLE_EVENT_KEY =
    "product_page-product_info_variant_upsell_eligible-action_category_other"

@Singleton
class VariantUpsellEligibleRecorder @Inject internal constructor(
    private val eventRecorder: EventRecorder,
) {
    fun record(
        sessionData: SessionData,
        requestId: String,
        eligibility: VariantUpsellEligibility,
    ) {
        eventRecorder.recordPeteEvent(
            sessionData = sessionData,
            request = RecordClientEventRequest(
                eventKey = VARIANT_UPSELL_ELIGIBLE_EVENT_KEY,
                parameterTokens = listOf(eligibility.productToken.id, requestId, eligibility.isShown.toString()),
            ),
            clientInitiated = false,
        )
    }
}
