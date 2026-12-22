package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.proto.data.RecordClientEventRequest
import com.faire.proto.data.ReferralCandidate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeZone

@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class ReferralTileDecisionRecorder @Inject constructor(
    private val eventRecorder: EventRecorder,
) {
    fun record(
        sessionData: SessionData,
        event: ReferralTileDecisionEvent,
        slot: Int,
        brandTokens: List<String>,
    ) {
        ReferralTileDecisionMetric.increment(
            ReferralTileDecisionMetric.Labels.DECISION withValue event.decision,
            ReferralTileDecisionMetric.Labels.VARIANT withValue ReferralTileDecisionMetric.Variant.of(event.arm),
            ReferralTileDecisionMetric.Labels.ENTRY_POINT withValue ReferralCandidate.EntryPoint.BYML_CAROUSEL,
            ReferralTileDecisionMetric.Labels.SOURCE_TYPE withValue event.row?.sourceType,
        )
        if (event.decision == ReferralTileDecision.WITHHELD_INELIGIBLE) return
        val requestId = event.requestId ?: return
        val row = event.row ?: return

        eventRecorder.recordPeteEvent(
            sessionData = sessionData,
            request = RecordClientEventRequest(
                eventKey = DECISION_EVENT_KEY,
                parameterTokens = listOf(
                    requestId,
                    event.decision.eventName,
                    row.entityType.name,
                    row.entityToken,
                    row.sourceType.name,
                    row.etlRunAt?.withZone(DateTimeZone.UTC)?.toString().orEmpty(),
                    row.serverRankIndex?.toString().orEmpty(),
                    event.inputRequired?.toString().orEmpty(),
                    slot.toString(),
                    brandTokens.take(MAX_BRAND_TOKENS).joinToString(","),
                    event.viewWindow?.windowViews?.toString().orEmpty(),
                    event.viewWindow?.pinGeneration?.toString().orEmpty(),
                    event.suppressedReason.orEmpty(),
                ),
            ),
            clientInitiated = false,
        )
    }

    companion object {
        const val DECISION_EVENT_KEY = "r2b_referrals-byml_referral_tile_decision-action_unknown"
    }
}

private const val MAX_BRAND_TOKENS = 8
