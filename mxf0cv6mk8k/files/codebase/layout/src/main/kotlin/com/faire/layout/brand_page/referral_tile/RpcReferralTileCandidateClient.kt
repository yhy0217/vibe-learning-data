package com.faire.layout.brand_page.referral_tile

import com.faire.api.ApiException
import com.faire.api.GatewayTimeoutException
import com.faire.api.RuntimeTimeoutException
import com.faire.brands.referrals.client.ReferralCandidateServingClient
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcDurationMetric.Outcome
import com.faire.proto.data.ReferralCandidate
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

private const val MAX_CAUSE_DEPTH = 8
private const val OKHTTP_CANCELED_MESSAGE = "Canceled"
private const val OKHTTP_TIMEOUT_MESSAGE = "timeout"

@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class RpcReferralTileCandidateClient @Inject constructor(
    private val referralCandidateServingClient: ReferralCandidateServingClient,
    private val clock: Clock,
    configVars: ConfigVars,
) : ReferralTileCandidateClient {
    private val clientTimeoutMillis = configVars.getLong(BackendConfigKey.REFERRAL_CANDIDATE_SERVING_CLIENT_TIMEOUT_MILLIS)

    override fun selectTopOne(retailerToken: Token<RETAILER>, userToken: Token<USER>): ReferralTileServingDecision? {
        val startedAtNanos = clock.nanoTime()
        val response = try {
            referralCandidateServingClient.selectTopReferralCandidate(
                retailerToken = retailerToken,
                userToken = userToken,
                entryPoint = ReferralCandidate.EntryPoint.BYML_CAROUSEL,
            )
        } catch (e: Exception) {
            val outcome = e.failureOutcome(elapsedMillis(startedAtNanos))
            recordDuration(startedAtNanos, outcome)
            throw if (outcome == Outcome.CANCELED) ReferralTileRpcCanceledException(e) else e
        }
        val decision = response?.let(ReferralTileServingDecisionMapper::fromWire)
        val isUnmappable = decision == null && (response?.served != null || response?.withheld != null)
        val outcome = when {
            decision is ReferralTileServingDecision.Served -> Outcome.TILE
            isUnmappable -> Outcome.ERROR
            else -> Outcome.NO_TILE
        }
        recordDuration(startedAtNanos, outcome)
        return decision
    }

    private fun recordDuration(startedAtNanos: Long, outcome: Outcome) {
        ReferralTileRpcDurationMetric.record(
            elapsedMillis(startedAtNanos),
            ReferralTileRpcDurationMetric.Labels.OUTCOME withValue outcome,
        )
    }

    private fun elapsedMillis(startedAtNanos: Long): Long = TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - startedAtNanos)

    private fun Exception.failureOutcome(elapsedMillis: Long): Outcome {
        val chain = generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
        return when {
            chain.any { it.isTimeout() } -> Outcome.TIMEOUT
            chain.any { it.isCancellation() } ->
                if (elapsedMillis >= clientTimeoutMillis) Outcome.TIMEOUT else Outcome.CANCELED
            else -> Outcome.ERROR
        }
    }

    private fun Throwable.isTimeout(): Boolean = this is SocketTimeoutException ||
        (this is InterruptedIOException && message == OKHTTP_TIMEOUT_MESSAGE) ||
        (this is ApiException && statusCode == GatewayTimeoutException.STATUS_CODE) ||
        this is RuntimeTimeoutException ||
        (this is GrpcException && grpcStatus == GrpcStatus.DEADLINE_EXCEEDED)

    private fun Throwable.isCancellation(): Boolean = this is CancellationException ||
        this is InterruptedException ||
        this is InterruptedIOException ||
        (this is StreamResetException && errorCode == ErrorCode.CANCEL) ||
        (this is GrpcException && grpcStatus == GrpcStatus.CANCELLED) ||
        (this is IOException && message == OKHTTP_CANCELED_MESSAGE)
}
