package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.proto.data.RecordClientEventRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidatesEventRecorder @Inject constructor(
    private val eventRecorder: EventRecorder,
) {
    fun record(
        sessionData: SessionData,
        requestId: String,
        arm: Arm,
        productTokens: List<String>,
        dueScores: List<Double>,
        dueScoresComputedAt: DateTime,
        brandTokens: List<String>,
        dlv2Scores: List<Double?>,
    ) {
        eventRecorder.recordPeteEvent(
            sessionData = sessionData,
            request = RecordClientEventRequest(
                eventKey = CANDIDATES_EVENT_KEY,
                parameterTokens = listOf(
                    requestId,
                    arm.name,
                    productTokens.joinToString(","),
                    dueScores.joinToString(","),
                    dueScoresComputedAt.withZone(DateTimeZone.UTC).toString(),
                    brandTokens.joinToString(","),
                    dlv2Scores.joinToString(",") { it?.toString().orEmpty() },
                ),
            ),
            clientInitiated = false,
        )
    }

    companion object {
        const val CANDIDATES_EVENT_KEY = "retailers-critical_restocks_candidates-action_category_unknown"
    }
}
