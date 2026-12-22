package com.faire.misk.logging

import com.faire.core.env.ServiceName
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.events.LatencyMetricSetting.ENABLE_ENDPOINT_LATENCY_METRICS_FOR_SERVICE
import com.faire.events.LatencyRecorder
import com.faire.settings.Settings
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.exceptions.ExceptionMapperResolver
import java.util.concurrent.TimeUnit
import javax.servlet.http.HttpServletRequest

private val logger = Logger.getLogger(ProductArea.WEBSERVER)
private val UNTRACKED_REQUESTS = setOf(
    "/_liveness",
    "/_readiness",
    "/backfila/run-batch",
    "/backfila/get-next-batch-range",
)

/**
 * Record endpoint latency and send it to kinesis/snowflake.
 *
 * This is the counterpart of [com.faire.webserver.logging.access.LatencyRecordingFilter]. Please keep them in sync.
 *
 */
internal class RequestLatencyRecordingInterceptor private constructor(
    private val currentRequest: ActionScoped<HttpServletRequest>,
    private val exceptionMapperResolver: ExceptionMapperResolver,
    private val latencyRecorder: LatencyRecorder,
    private val settings: Settings,
    private val serviceName: ServiceName,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        val request = currentRequest.get()
        val stopwatch = Stopwatch.createStarted()
        var statusCodes: StatusCodes? = null
        try {
            chain.proceed(chain.httpCall)
        } catch (th: Throwable) {
            statusCodes = th.toStatusCodes(exceptionMapperResolver)
            throw th
        } finally {
            if (request.requestURI !in UNTRACKED_REQUESTS &&
                settings.get(ENABLE_ENDPOINT_LATENCY_METRICS_FOR_SERVICE).contains(serviceName)
            ) {
                val statusCode = statusCodes?.http ?: chain.httpCall.statusCode
                val duration = stopwatch.elapsed(TimeUnit.NANOSECONDS)

                try {
                    latencyRecorder.recordEndpointLatency(
                        latencyInMs = duration / 1_000_000,
                        requestUrl = request.requestURI,
                        requestId = request.getHeader(RequestInformation.REQUEST_ID_HEADER),
                        httpMethod = request.method,
                        returnStatus = statusCode.toString(),
                        serviceName = serviceName.serviceName,
                    )
                } catch (th: Throwable) {
                    logger.error(
                        th,
                        "Could not record endpoint latency",
                    )
                }
            }
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val currentRequest: @JvmSuppressWildcards ActionScoped<HttpServletRequest>,
        private val exceptionMapperResolver: ExceptionMapperResolver,
        private val latencyRecorder: LatencyRecorder,
        private val settings: Settings,
        private val serviceName: ServiceName,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor {
            return RequestLatencyRecordingInterceptor(
                currentRequest = currentRequest,
                exceptionMapperResolver = exceptionMapperResolver,
                latencyRecorder = latencyRecorder,
                settings = settings,
                serviceName = serviceName,
            )
        }
    }
}
