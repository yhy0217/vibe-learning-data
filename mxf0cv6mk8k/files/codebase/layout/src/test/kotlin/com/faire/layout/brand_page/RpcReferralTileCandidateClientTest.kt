package com.faire.layout.brand_page

import com.faire.api.ApiException
import com.faire.api.GatewayTimeoutException
import com.faire.api.InternalServiceException
import com.faire.api.RuntimeTimeoutException
import com.faire.brands.referrals.client.FakeReferralCandidateServingClient
import com.faire.brands.referrals.client.ReferralCandidateServingClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_LEAD_REFERRAL
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidate
import com.faire.layout.brand_page.referral_tile.ReferralTileRowContext
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcCanceledException
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcDurationMetric
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcDurationMetric.Labels.OUTCOME
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcDurationMetric.Outcome
import com.faire.layout.brand_page.referral_tile.ReferralTileServingDecision
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.layout.brand_page.referral_tile.ReferralTileViewWindow
import com.faire.layout.brand_page.referral_tile.RpcReferralTileCandidateClient
import com.faire.proto.brand.referral_candidates.ReferralCandidateRowContext
import com.faire.proto.brand.referral_candidates.ReferralCandidateViewWindow
import com.faire.proto.brand.referral_candidates.SelectTopReferralCandidateResponse
import com.faire.proto.brand.referral_candidates.ServedReferralCandidate
import com.faire.proto.brand.referral_candidates.WithheldReferralCandidate
import com.faire.proto.data.ApiError
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ReferralCandidate
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.mockk.every
import io.mockk.mockk
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException

private const val DISPLAY_NAME = "Stalled Brand"
private const val CLIENT_TIMEOUT_MILLIS = 300L

private val ETL_RUN_AT = DateTime.parse("2026-10-15T02:00:00Z").withZone(DateTimeZone.UTC)
private val SENT_AT = DateTime.parse("2026-09-01T12:00:00Z").withZone(DateTimeZone.UTC)
private val ENTITY_TOKEN = Token.generate<BRAND_LEAD_REFERRAL>().id

@TagProductArea(ProductArea.R2B_REFERRALS)
@ExtendWith(TestMetricsExtension::class)
internal class RpcReferralTileCandidateClientTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()
    private val servingClient = FakeReferralCandidateServingClient()
    private val clock = TestClock()
    private var callMillis = 0L
    private val timedServingClient = object : ReferralCandidateServingClient {
        override fun selectTopReferralCandidate(
            retailerToken: Token<RETAILER>,
            userToken: Token<USER>,
            entryPoint: ReferralCandidate.EntryPoint,
        ): SelectTopReferralCandidateResponse? {
            clock.advance(callMillis)
            return servingClient.selectTopReferralCandidate(retailerToken, userToken, entryPoint)
        }
    }
    private val configVars = mockk<ConfigVars> {
        every { getLong(BackendConfigKey.REFERRAL_CANDIDATE_SERVING_CLIENT_TIMEOUT_MILLIS) } returns CLIENT_TIMEOUT_MILLIS
    }
    private val client = RpcReferralTileCandidateClient(timedServingClient, clock, configVars)
    private val heroImage = Image(url = "https://cdn.faire.com/hero.png")
    private val maxReward = FaireMoney(amountCents = 50_000, currency = "CAD")
    private val wireRow = ReferralCandidateRowContext(
        entityType = ReferralCandidate.EntityType.BRAND_LEAD_REFERRAL,
        entityToken = ENTITY_TOKEN,
        etlRunAt = ETL_RUN_AT.millis,
        sourceType = "OWN_STALLED_REFERRAL",
        generatorVersion = "own_stalled@1.0.0",
        identityFlags = listOf("GENERIC_NAME"),
        rankConfigVersion = "rank-v3.0",
        heroImageType = ReferralCandidate.HeroImageType.RETAILER_CATEGORY,
        avatarImageType = "MONOGRAM",
        serverRankIndex = 2,
    )
    private val row = ReferralTileRowContext(
        entityType = ReferralCandidate.EntityType.BRAND_LEAD_REFERRAL,
        entityToken = ENTITY_TOKEN,
        etlRunAt = ETL_RUN_AT,
        sourceType = ReferralTileSourceType.OWN_STALLED_REFERRAL,
        heroImageType = ReferralCandidate.HeroImageType.RETAILER_CATEGORY,
        serverRankIndex = 2,
    )

    @Test
    fun `asks brands-service for the BYML carousel candidate and maps a served decision`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                maxReward = maxReward,
                priorReferralSentAt = SENT_AT.millis,
                row = wireRow,
                viewWindow = ReferralCandidateViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )

        val decision = client.selectTopOne(retailerToken, userToken)

        assertThat(servingClient.selectTopCalls).containsExactly(
            FakeReferralCandidateServingClient.RecordedSelectTopCall(
                retailerToken = retailerToken,
                userToken = userToken,
                entryPoint = ReferralCandidate.EntryPoint.BYML_CAROUSEL,
            ),
        )
        assertThat(decision).isEqualTo(
            ReferralTileServingDecision.Served(
                candidate = ReferralTileCandidate(
                    displayName = DISPLAY_NAME,
                    inputRequired = false,
                    heroImage = heroImage,
                    avatarImage = null,
                    maxReward = maxReward,
                    priorReferralSentAt = SENT_AT,
                    row = row,
                ),
                viewWindow = ReferralTileViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )
    }

    @Test
    fun `maps a served control decision with a zero view window`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                maxReward = maxReward,
                row = wireRow,
                viewWindow = ReferralCandidateViewWindow(windowViews = 0L, pinGeneration = 0),
            ),
        )

        val decision = client.selectTopOne(retailerToken, userToken)

        assertThat(decision).isInstanceOf(ReferralTileServingDecision.Served::class.java)
        assertThat((decision as ReferralTileServingDecision.Served).viewWindow)
            .isEqualTo(ReferralTileViewWindow(windowViews = 0, pinGeneration = 0))
    }

    @Test
    fun `maps a suppressed withheld decision with its top row`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            withheld = WithheldReferralCandidate(
                reason = "SUPPRESSED",
                reasonCounts = mapOf("SUPPRESSED" to 1),
                suppressedReason = "DISMISSED",
                topRow = wireRow,
                eligibleForAssignment = true,
            ),
        )

        assertThat(client.selectTopOne(retailerToken, userToken)).isEqualTo(
            ReferralTileServingDecision.Withheld(
                reason = "SUPPRESSED",
                suppressedReason = "DISMISSED",
                topRow = row,
                viewWindow = null,
                eligibleForAssignment = true,
            ),
        )
    }

    @Test
    fun `maps a source the layout does not know to UNKNOWN`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            withheld = WithheldReferralCandidate(
                reason = "SUPPRESSED",
                suppressedReason = "DISMISSED",
                topRow = wireRow.copy(sourceType = "SOMETHING_NEW"),
                eligibleForAssignment = true,
            ),
        )

        val withheld = client.selectTopOne(retailerToken, userToken) as ReferralTileServingDecision.Withheld

        assertThat(withheld.topRow?.sourceType).isEqualTo(ReferralTileSourceType.UNKNOWN)
    }

    @Test
    fun `times a served decision as a tile`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                maxReward = maxReward,
                row = wireRow,
                viewWindow = ReferralCandidateViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )

        client.selectTopOne(retailerToken, userToken)

        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TILE)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a missing decision as no tile`() {
        servingClient.selectTopResponse = null

        client.selectTopOne(retailerToken, userToken)

        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.NO_TILE)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a call timeout and rethrows it`() {
        servingClient.selectTopError = InterruptedIOException("timeout")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(InterruptedIOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a gRPC deadline as a timeout`() {
        servingClient.selectTopError = GrpcException(GrpcStatus.DEADLINE_EXCEEDED, "deadline exceeded")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }.isInstanceOf(GrpcException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a gateway timeout as a timeout`() {
        servingClient.selectTopError = ApiException.gatewayTimeout("deadline exceeded")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(GatewayTimeoutException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a timeout wrapped around a canceled call as a timeout`() {
        servingClient.selectTopError = InterruptedIOException("timeout").apply { initCause(IOException("Canceled")) }

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(InterruptedIOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a canceled okhttp call as canceled`() {
        servingClient.selectTopError = IOException("Canceled")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(IOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times an http2 stream canceled by the client as canceled`() {
        servingClient.selectTopError = StreamResetException(ErrorCode.CANCEL)

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(StreamResetException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times an interrupted call as canceled, not a timeout`() {
        servingClient.selectTopError = InterruptedIOException("interrupted")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(InterruptedIOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a request deadline that stops the call as a timeout`() {
        servingClient.selectTopError = RuntimeTimeoutException("request deadline is already or almost exceeded")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(RuntimeTimeoutException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a call canceled at the client timeout as a timeout`() {
        callMillis = CLIENT_TIMEOUT_MILLIS
        servingClient.selectTopError = IOException("Canceled")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }.isInstanceOf(IOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times an okio deadline at the client timeout as a timeout`() {
        callMillis = CLIENT_TIMEOUT_MILLIS
        servingClient.selectTopError = InterruptedIOException("deadline reached")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(InterruptedIOException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a cancelled future as canceled`() {
        servingClient.selectTopError = CancellationException("cancelled")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(CancellationException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times an interrupted thread as canceled`() {
        servingClient.selectTopError = IllegalStateException("aborted", InterruptedException())

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(IllegalStateException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `does not look for a timeout past the cause depth limit`() {
        val buried = (1..8).fold<Int, Throwable>(SocketTimeoutException("read timed out")) { cause, depth ->
            IllegalStateException("wrapper $depth", cause)
        }
        servingClient.selectTopError = buried

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(IllegalStateException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a gRPC cancellation as canceled`() {
        servingClient.selectTopError = GrpcException(GrpcStatus.CANCELLED, "canceled")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(ReferralTileRpcCanceledException::class.java)
            .hasCauseInstanceOf(GrpcException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.CANCELED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a brands-service view window timeout as a timeout`() {
        servingClient.selectTopError = ApiException.internalServiceException(
            ApiError(statusCode = GatewayTimeoutException.STATUS_CODE, message = "Timed out reading the view window"),
        )

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }
            .isInstanceOf(InternalServiceException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `times a failed call as an error and rethrows it`() {
        servingClient.selectTopError = GrpcException(GrpcStatus.UNAVAILABLE, "brands-service down")

        assertThatThrownBy { client.selectTopOne(retailerToken, userToken) }.isInstanceOf(GrpcException::class.java)
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `fails closed when brands-service returns no decision`() {
        servingClient.selectTopResponse = null

        assertThat(client.selectTopOne(retailerToken, userToken)).isNull()
    }

    @Test
    fun `fails closed on a served decision missing a required field`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                row = wireRow,
                viewWindow = ReferralCandidateViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )

        assertThat(client.selectTopOne(retailerToken, userToken)).isNull()
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `serves a tile whose row is missing logging-only fields`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                maxReward = maxReward,
                row = wireRow.copy(etlRunAt = null, serverRankIndex = null),
                viewWindow = ReferralCandidateViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )

        val served = client.selectTopOne(retailerToken, userToken) as ReferralTileServingDecision.Served

        assertThat(served.candidate.row).isEqualTo(
            row.copy(etlRunAt = null, serverRankIndex = null),
        )
        assertThatMetric(ReferralTileRpcDurationMetric)
            .withLabels(OUTCOME withValue Outcome.TILE)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `fails closed on a served row without its source type`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = DISPLAY_NAME,
                inputRequired = false,
                heroImage = heroImage,
                maxReward = maxReward,
                row = wireRow.copy(sourceType = null),
                viewWindow = ReferralCandidateViewWindow(windowViews = 3L, pinGeneration = 2),
            ),
        )

        assertThat(client.selectTopOne(retailerToken, userToken)).isNull()
    }

    @Test
    fun `fails closed on an assignable withheld decision without its top row`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            withheld = WithheldReferralCandidate(reason = "SUPPRESSED", eligibleForAssignment = true),
        )

        assertThat(client.selectTopOne(retailerToken, userToken)).isNull()
    }

    @Test
    fun `fails closed on an assignable withheld decision without its suppressed reason`() {
        servingClient.selectTopResponse = SelectTopReferralCandidateResponse(
            withheld = WithheldReferralCandidate(reason = "SUPPRESSED", topRow = wireRow, eligibleForAssignment = true),
        )

        assertThat(client.selectTopOne(retailerToken, userToken)).isNull()
    }
}
