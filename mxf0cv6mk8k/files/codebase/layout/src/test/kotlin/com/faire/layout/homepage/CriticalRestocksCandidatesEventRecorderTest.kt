package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.layout.homepage.CriticalRestocksCandidatesEventRecorder.Companion.CANDIDATES_EVENT_KEY
import com.faire.proto.data.RecordClientEventRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidatesEventRecorderTest {
    private val recordedRequests = mutableListOf<Triple<SessionData, RecordClientEventRequest, Boolean>>()
    private val eventRecorder = mockk<EventRecorder> {
        every { recordPeteEvent(any(), any(), any()) } answers {
            recordedRequests += Triple(firstArg(), secondArg(), thirdArg())
            true
        }
    }
    private val sessionData = mockk<SessionData>()
    private val recorder = CriticalRestocksCandidatesEventRecorder(eventRecorder)

    @Test
    fun `records a backend PETE event with the candidates, scores, brands and dlv2 scores`() {
        recorder.record(
            sessionData = sessionData,
            requestId = "req_1",
            arm = Arm.CONTROL,
            productTokens = listOf("p_1", "p_2"),
            dueScores = listOf(0.31, 0.2),
            dueScoresComputedAt = DateTime.parse("2026-10-20T17:00:00.000-07:00"),
            brandTokens = listOf("b_1", "b_2"),
            dlv2Scores = listOf(0.85, null),
        )

        assertThat(recordedRequests).containsExactly(
            Triple(
                sessionData,
                RecordClientEventRequest(
                    eventKey = CANDIDATES_EVENT_KEY,
                    parameterTokens = listOf(
                        "req_1",
                        "CONTROL",
                        "p_1,p_2",
                        "0.31,0.2",
                        "2026-10-21T00:00:00.000Z",
                        "b_1,b_2",
                        "0.85,",
                    ),
                ),
                false,
            ),
        )
    }
}
