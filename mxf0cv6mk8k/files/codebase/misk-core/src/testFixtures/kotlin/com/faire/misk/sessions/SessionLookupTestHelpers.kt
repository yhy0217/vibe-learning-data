package com.faire.misk.sessions

import com.faire.core.session.SessionDurationConstants.LOGGED_OUT_SESSION_SECONDS
import com.faire.core.session.SessionDurationConstants.SESSION_EXPIRY_BUFFER_HOURS
import com.faire.core.time.Clock
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.MetricLabel
import com.faire.metrics.model.TypedMetric
import com.faire.misk.sessions.SessionDataLookupService.Companion.LOOKUP_TYPE_METRICS_TAG
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES
import com.faire.misk.sessions.SessionDataLookupService.Companion.STATUS_LABEL
import com.faire.misk.sessions.SessionDataLookupService.Companion.TYPE_LABEL
import com.squareup.wire.GrpcCall
import com.squareup.wire.GrpcMethod
import com.squareup.wire.ProtoAdapter
import okio.ByteString
import okio.Timeout
import org.assertj.core.api.Assertions.assertThat

/**
 * A valid-looking cookie payload that passes [com.faire.core.session.SessionCookieCodec.isSessionCookieString]
 * so that the lookup routes through the gRPC path rather than the unknown-token short-circuit.
 */
fun makeCookieLikeToken(payload: String): String {
    val base64 = ByteString.of(*payload.toByteArray()).base64()
    val digest = ByteString.of(*"digest".toByteArray()).base64()
    return "$base64--$digest"
}

/** Expected logged-out session expiry millis from [SessionDataLookupCoreService.loggedOutExpiresAt]. */
fun expectedLoggedOutExpiresAt(
    clock: Clock,
    durationSeconds: Int = LOGGED_OUT_SESSION_SECONDS,
): Long = clock.currentDateTime()
    .plusSeconds(durationSeconds)
    .plusHours(SESSION_EXPIRY_BUFFER_HOURS)
    .millis

fun assertSessionLookupMetricLogged(
    metricsClient: FakeMetricsClient,
    type: SESSION_LOOKUP_TYPES,
    status: SESSION_LOOKUP_STATUS,
) {
    val dimensions = listOf(
        MetricLabel(TYPE_LABEL, type.name.lowercase()),
        MetricLabel(STATUS_LABEL, status.name.lowercase()),
    )
    assertThat(
        metricsClient.getAllMetricsByTypeAndIdentifier(
            type = TypedMetric.MetricType.COUNTER,
            name = LOOKUP_TYPE_METRICS_TAG,
            dimensions = dimensions,
        ),
    ).hasSize(1)
    assertThat(
        metricsClient.getCounterValueByIdentifier(
            name = LOOKUP_TYPE_METRICS_TAG,
            dimensions = dimensions,
        ),
    ).isEqualTo(1.0)
}

/**
 * Lightweight stand-in for a [GrpcCall] that lets unit tests configure the request handler without
 * pulling in a real wire client. Mirrors only the surface that production code reads.
 */
@Suppress("UNCHECKED_CAST")
fun <S : Any, T : Any> recordingGrpcCall(
    path: String,
    handler: (S) -> T,
): GrpcCall<S, T> {
    return object : GrpcCall<S, T> {
        override val timeout: Timeout = Timeout.NONE
        override val method: GrpcMethod<S, T> = GrpcMethod(
            path = path,
            requestAdapter = ProtoAdapter.STRUCT_VALUE as ProtoAdapter<S>,
            responseAdapter = ProtoAdapter.STRUCT_VALUE as ProtoAdapter<T>,
        )
        override var requestMetadata: Map<String, String> = mapOf()
        override val responseMetadata: Map<String, String>? = null

        override fun cancel(): Unit = Unit
        override fun clone(): GrpcCall<S, T> = recordingGrpcCall(path, handler)
        override fun isCanceled(): Boolean = false
        override fun isExecuted(): Boolean = false

        override fun enqueue(request: S, callback: GrpcCall.Callback<S, T>): Unit =
            error("enqueue is not supported in unit tests")

        override suspend fun execute(request: S): T = handler(request)

        override fun executeBlocking(request: S): T = handler(request)
    }
}
