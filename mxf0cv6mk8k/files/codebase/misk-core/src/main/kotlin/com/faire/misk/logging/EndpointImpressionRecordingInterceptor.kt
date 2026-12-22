package com.faire.misk.logging

import com.faire.api_impressions.DoNotRecordEndpointImpression
import com.faire.api_impressions.Endpoint
import com.faire.api_impressions.EndpointImpressionRecorder
import com.faire.core.time.Clock
import com.faire.misk.web.pathPattern
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.actions.LivenessCheckAction
import misk.web.actions.NotFoundAction
import misk.web.actions.ReadinessCheckAction
import misk.web.actions.StatusAction
import java.time.Instant
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.jvm.javaMethod

private val UNTRACKED_REQUEST_FUNCTIONS = setOf(
    LivenessCheckAction::livenessCheck.javaMethod!!,
    ReadinessCheckAction::readinessCheck.javaMethod!!,
    StatusAction::getStatus.javaMethod!!,
    NotFoundAction::notFound.javaMethod!!,
)

internal class EndpointImpressionRecordingInterceptor private constructor(
    private val endpointImpressionRecorder: EndpointImpressionRecorder,
    private val clock: Clock,
    private val endpoint: Endpoint,
    private val podStartedAt: Instant,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        endpointImpressionRecorder.recordEndpointImpression(
            endpoint = endpoint,
            podStartedAt = podStartedAt,
            now = clock.currentInstant(),
        )
        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val endpointImpressionRecorder: EndpointImpressionRecorder,
        private val clock: Clock,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor? {
            // Don't track impressions for default misk actions since they're noisy and not useful
            if (action.functionAsJavaMethod in UNTRACKED_REQUEST_FUNCTIONS) return null

            val endpoint = Endpoint.fromAction(action) ?: return null

            // Short-circuit if we don't record impressions for the given endpoint
            if (endpoint.doNotRecordImpressions) return null

            val podStartedAt = clock.currentInstant()
            endpointImpressionRecorder.recordServerStarted(endpoint, podStartedAt)
            return EndpointImpressionRecordingInterceptor(
                endpointImpressionRecorder = endpointImpressionRecorder,
                clock = clock,
                endpoint = endpoint,
                podStartedAt = podStartedAt,
            )
        }
    }
}

private fun Endpoint.Companion.fromAction(action: Action): Endpoint? {
    val path = action.pathPattern() ?: return null
    return Endpoint(
        httpMethod = action.dispatchMechanism.method,
        path = path,
        doNotRecordImpressions = action.function.hasAnnotation<DoNotRecordEndpointImpression>(),
    )
}
