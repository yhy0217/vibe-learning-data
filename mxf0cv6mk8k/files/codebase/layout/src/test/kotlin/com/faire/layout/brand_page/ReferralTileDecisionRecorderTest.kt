package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.layout.brand_page.referral_tile.ReferralTileDecision
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionEvent
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.DECISION
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.ENTRY_POINT
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.SOURCE_TYPE
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.VARIANT
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionRecorder
import com.faire.layout.brand_page.referral_tile.ReferralTileRowContext
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.layout.brand_page.referral_tile.ReferralTileViewWindow
import com.faire.proto.data.RecordClientEventRequest
import com.faire.proto.data.ReferralCandidate
import com.faire.referrals.r2b.R2BOneClickReferralTileArm
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class ReferralTileDecisionRecorderTest {
    private val eventRecorder = mockk<EventRecorder> {
        every { recordPeteEvent(any(), any(), any()) } returns true
    }
    private val sessionData = mockk<SessionData>()
    private val recorder = ReferralTileDecisionRecorder(eventRecorder)
    private val entityToken = Token.generate<BRAND>()
    private val brandTokens = List(9) { Token.generate<BRAND>().id }
    private val row = ReferralTileRowContext(
        entityType = ReferralCandidate.EntityType.BRAND,
        entityToken = entityToken.id,
        etlRunAt = DateTime.parse("2026-10-14T19:00:00.000-07:00"),
        sourceType = ReferralTileSourceType.POS_TABLE,
        heroImageType = ReferralCandidate.HeroImageType.BRAND_CATEGORY,
        serverRankIndex = 2,
    )

    @Test
    fun `records the served decision with its slot, the first 8 brands and the etl run in UTC`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.SERVED).copy(
                inputRequired = true,
                viewWindow = ReferralTileViewWindow(windowViews = 3, pinGeneration = 1),
            ),
            slot = 5,
            brandTokens = brandTokens,
        )

        verifyRecorded(
            listOf(
                "req_1",
                "served",
                "BRAND",
                entityToken.id,
                "POS_TABLE",
                "2026-10-15T02:00:00.000Z",
                "2",
                "true",
                "5",
                brandTokens.take(8).joinToString(","),
                "3",
                "1",
                "",
            ),
        )
    }

    @Test
    fun `leaves the fields a suppressed decision doesn't have empty`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.WITHHELD_SUPPRESSED).copy(suppressedReason = "VIEW_CAP_REACHED"),
            slot = 1,
            brandTokens = brandTokens.take(2),
        )

        verifyRecorded(
            listOf(
                "req_1",
                "withheld_suppressed",
                "BRAND",
                entityToken.id,
                "POS_TABLE",
                "2026-10-15T02:00:00.000Z",
                "2",
                "",
                "1",
                brandTokens.take(2).joinToString(","),
                "",
                "",
                "VIEW_CAP_REACHED",
            ),
        )
    }

    @Test
    fun `leaves a row's missing logging fields empty`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.WITHHELD_CONTROL).copy(
                row = row.copy(etlRunAt = null, serverRankIndex = null),
            ),
            slot = 1,
            brandTokens = brandTokens.take(1),
        )

        verifyRecorded(
            listOf("req_1", "withheld_control", "BRAND", entityToken.id, "POS_TABLE", "", "", "", "1", brandTokens.first(), "", "", ""),
        )
    }

    @Test
    fun `records no PETE event without a request id`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.WITHHELD_CONTROL).copy(requestId = null),
            slot = 5,
            brandTokens = listOf(),
        )

        verify(exactly = 0) { eventRecorder.recordPeteEvent(any(), any(), any()) }
    }

    @Test
    fun `counts every decision in the metric and records no PETE event for an ineligible one`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.WITHHELD_INELIGIBLE).copy(
                arm = null,
                ineligibleReason = "ALREADY_REFERRED",
                row = null,
            ),
            slot = 5,
            brandTokens = listOf(),
        )

        assertThatMetric(ReferralTileDecisionMetric)
            .withLabels(
                DECISION withValue ReferralTileDecision.WITHHELD_INELIGIBLE,
                VARIANT withValue ReferralTileDecisionMetric.Variant.UNASSIGNED,
                ENTRY_POINT withValue ReferralCandidate.EntryPoint.BYML_CAROUSEL,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        verify(exactly = 0) { eventRecorder.recordPeteEvent(any(), any(), any()) }
    }

    @Test
    fun `tags the decision metric with the row's source type`() {
        recorder.record(
            sessionData = sessionData,
            event = event(ReferralTileDecision.SERVED).copy(
                row = row.copy(sourceType = ReferralTileSourceType.SEARCHED_BRAND),
                inputRequired = false,
                viewWindow = ReferralTileViewWindow(windowViews = 1, pinGeneration = 1),
            ),
            slot = 3,
            brandTokens = brandTokens,
        )

        assertThatMetric(ReferralTileDecisionMetric)
            .withLabels(
                DECISION withValue ReferralTileDecision.SERVED,
                VARIANT withValue ReferralTileDecisionMetric.Variant.TREATMENT,
                ENTRY_POINT withValue ReferralCandidate.EntryPoint.BYML_CAROUSEL,
                SOURCE_TYPE withValue ReferralTileSourceType.SEARCHED_BRAND,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun event(decision: ReferralTileDecision): ReferralTileDecisionEvent = ReferralTileDecisionEvent(
        decision = decision,
        requestId = "req_1",
        arm = R2BOneClickReferralTileArm.TREATMENT,
        row = row,
    )

    private fun verifyRecorded(parameterTokens: List<String>) {
        verify {
            eventRecorder.recordPeteEvent(
                sessionData = sessionData,
                request = RecordClientEventRequest(
                    eventKey = REGISTERED_PETE_KEY,
                    parameterTokens = parameterTokens,
                ),
                clientInitiated = false,
            )
        }
    }
}

private const val REGISTERED_PETE_KEY = "r2b_referrals-byml_referral_tile_decision-action_unknown"
