package com.faire.misk.logging

import com.faire.api.ApiException
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogLevel
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.core.wire.LoggingGsonFactory
import com.faire.deadline.DeadlineProvider
import com.faire.deadline.DeadlineProvider.Companion.DEADLINE_EXCEEDED_WARNING_THRESHOLD
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.misk.web.marshall.MarshallerResponseHolder
import com.faire.misk.web.marshall.RequestHolder
import com.faire.scope.ActionLoggingMetadata
import com.faire.settings.SecuritySetting.ENABLE_REQUEST_RESPONSE_BODY_LOGGING
import com.faire.settings.Settings
import com.faire.webserver.logging.RequestLoggingContext
import com.google.common.base.Stopwatch
import com.google.gson.Gson
import com.squareup.moshi.rawType
import com.squareup.wire.GrpcStatus
import datadog.trace.api.interceptor.MutableSpan
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.Response
import misk.web.actions.LivenessCheckAction
import misk.web.actions.ReadinessCheckAction
import misk.web.exceptions.ExceptionMapperResolver
import misk.web.interceptors.LogRateLimiter
import java.lang.reflect.ParameterizedType
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.servlet.http.HttpServletRequest
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.javaMethod

private const val MAX_DATA_SIZE_BYTES = 64 * 1024

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

/**
 * Logs the request.
 *
 * This is the counterpart of [com.faire.webserver.logging.access.AccessLoggingFilter]. Please keep them in sync.
 */
internal class RequestLoggingInterceptor private constructor(
    private val currentRequest: ActionScoped<HttpServletRequest>,
    private val currentRequestInformation: ActionScopedOptional<RequestInformation>,
    private val tracer: Tracer,
    private val logRateLimiter: LogRateLimiter,
    private val rateLimitAccessLogging: RateLimitAccessLogging?,
    private val logResponse: LogResponse?,
    private val logRequest: LogRequest?,
    private val doNotLogRequest: DoNotLogRequest?,
    private val clock: Clock,
    private val deadlineProvider: DeadlineProvider,
    private val exceptionMapperResolver: ExceptionMapperResolver,
    private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
    private val loggingGsonFactory: LoggingGsonFactory,
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    private val additionalMetadata: ActionScoped<ActionLoggingMetadata>,
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
    private val settings: Settings,
) : NetworkInterceptor {
    private val gson: Gson = loggingGsonFactory.create()

    /**
     * Determines whether the request body should be logged based on annotations.
     *
     * Request bodies are only logged when the endpoint is annotated with [LogRequest].
     * [DoNotLogRequest] is still honored for backwards compatibility, but is redundant
     * since the default is to not log request bodies.
     */
    private fun shouldLogRequestBody(): Boolean {
        if (doNotLogRequest != null) {
            return false
        }

        return logRequest != null
    }

    override fun intercept(chain: NetworkChain) {
        val startedAtMillis = clock.currentTimeMillis()
        val stopwatch = Stopwatch.createStarted()
        val deadline = deadlineProvider.get()?.let { Duration.between(clock.currentInstant(), it) }
        var statusCodes: StatusCodes? = null
        try {
            chain.proceed(chain.httpCall)
        } catch (th: Throwable) {
            statusCodes = th.toStatusCodes(exceptionMapperResolver)
            actionScopedMarshallerResponseHolder.get().exceptionalStatusCodes = statusCodes
            // Rethrow up to misk, which will prepare and return proper HTTP response code to the client.
            throw th
        } finally {
            logAccess(
                chain,
                stopwatch,
                deadline,
                statusCodes,
                startedAtMillis,
            )
        }
    }

    private fun logAccess(
        chain: NetworkChain,
        stopwatch: Stopwatch,
        deadline: Duration?,
        statusCodes: StatusCodes?,
        startedAtMillis: Long,
    ) {
        val request = currentRequest.get()
        val span = tracer.activeSpan()
        // If we never threw an exception, assume the httpCall status code is correct
        val statusCode = statusCodes?.http ?: chain.httpCall.statusCode
        val duration = stopwatch.elapsed(TimeUnit.NANOSECONDS)
        val metadata = mutableMapOf<String, Any>(
            LogMetadataKeys.DURATION_NS to duration,
            LogMetadataKeys.RESPONSE_STATUS_CODE to statusCode,
            LogMetadataKeys.STARTED_AT to Instant.ofEpochMilli(startedAtMillis).toString(),
            // TODO(robert.ma): Add RESPONSE_CONTENT_TYPE.
        )
        metadata.putAll(RequestLoggingContext.getLoggingMetadata(currentRequestInformation.getOrThrow()))
        val grpcStatusLog = if (chain.httpCall.dispatchMechanism == DispatchMechanism.GRPC) {
            val grpcStatus = statusCodes?.grpc ?: GrpcStatus.OK.code
            metadata[LogMetadataKeys.RESPONSE_GRPC_STATUS_CODE] = grpcStatus
            if (span is MutableSpan) span.localRootSpan.setTag(LogMetadataKeys.RESPONSE_GRPC_STATUS_CODE, grpcStatus)
            "grpc-status=$grpcStatus"
        } else {
            ""
        }

        // Only log ERROR if the status is 5xx, that means something went wrong
        // Other http return codes are caused by exception throws, such as 403s/404s/301s,
        // but those aren't fatal and are instead regular endpoint responses
        val isWarning = statusCode in 400 until 500
        val isError = statusCode >= 500

        var pastDeadline = false
        if (deadline != null) {
            tracer.activeSpan().setTag(LogMetadataKeys.REQUEST_DEADLINE_MS, deadline.toMillis())
            metadata[LogMetadataKeys.REQUEST_DEADLINE_MS] = deadline.toMillis()
            if (duration > (deadline + DEADLINE_EXCEEDED_WARNING_THRESHOLD).toNanos()) {
                pastDeadline = true
            }
        }

        val rateLimit = if (isError || (isWarning && rateLimitAccessLogging?.bypassLimitForWarningLogs == true)) {
            0
        } else {
            rateLimitAccessLogging?.ratePerSecond ?: 0
        }
        val loggingBucketId = LogRateLimiter.LogBucketId(actionClass = chain.action.name, isError = isError)

        val isBodyLoggingEnabled = settings.get(ENABLE_REQUEST_RESPONSE_BODY_LOGGING)

        // TODO(robert.ma): Do not log when response content type is HTML.
        if (isBodyLoggingEnabled && (logResponse != null || statusCode in 400..510)) {
            val responseBodyContent = actionScopedMarshallerResponseHolder.get().response?.let { response ->
                val actionReturnType = chain.action.returnType.typeLiteral().type
                val responseType = when {
                    // we know that Response only has one type argument, which is the encapsulated response type
                    actionReturnType.rawType == Response::class.java && actionReturnType is ParameterizedType -> {
                        actionReturnType.actualTypeArguments[0]
                    }
                    else -> actionReturnType.rawType
                }
                gson.toJson(response, responseType)
            } ?: (statusCodes?.unwrapped as? ApiException)?.error?.let {
                apiErrorJsonSerializer.serialize(it)
            }
            if (responseBodyContent != null) {
                metadata[LogMetadataKeys.RESPONSE_DATA] = responseBodyContent.take(MAX_DATA_SIZE_BYTES)
            }
        }

        val requestType = chain.action.requestType
        if (isBodyLoggingEnabled && shouldLogRequestBody() && requestType != null) {
            val requestBodyContent = (actionScopedRequestHolder.get().request)?.let {
                gson.toJson(it, requestType.typeLiteral().type)
            }
            if (requestBodyContent != null) {
                metadata[LogMetadataKeys.REQUEST_DATA] = requestBodyContent.take(MAX_DATA_SIZE_BYTES)
            }
        }

        val actionMetadata = additionalMetadata.getIfInScope()
        if (actionMetadata != null) {
            for ((key, value) in actionMetadata) {
                // do not overwrite existing keys to prevent clobbering keys added here
                metadata.putIfAbsent(key, value)
                span.setTag(key, value.toString())
            }
        }

        if (logRateLimiter.tryAcquire(loggingBucketId, rateLimit) || pastDeadline) {
            val query = request.queryString?.let { "?$it" } ?: ""
            logger.log(
                level = if (isError) {
                    LogLevel.ERROR
                } else if (pastDeadline || isWarning) {
                    LogLevel.WARN
                } else {
                    LogLevel.INFO
                },
                throwable = statusCodes?.unwrapped,
                metadata = metadata,
                message = "RESPONSE: ${request.method} ${request.requestURI}$query " +
                    "status=$statusCode $grpcStatusLog duration=${duration / 1_000_000}ms" +
                    if (pastDeadline) " EXCEEDED DEADLINE" else "",
            )
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val currentRequest: @JvmSuppressWildcards ActionScoped<HttpServletRequest>,
        private val currentRequestInformation: ActionScopedOptional<RequestInformation>,
        private val tracer: Tracer,
        private val logRateLimiter: LogRateLimiter,
        private val clock: Clock,
        private val deadlineProvider: DeadlineProvider,
        private val exceptionMapperResolver: ExceptionMapperResolver,
        private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
        private val loggingGsonFactory: LoggingGsonFactory,
        private val additionalMetadata: ActionScoped<ActionLoggingMetadata>,
        private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
        private val settings: Settings,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor? {
            if (action.functionAsJavaMethod in skipList) {
                return null
            }

            val logResponse = action.function.findAnnotation<LogResponse>()
            val logRequest = action.function.findAnnotation<LogRequest>()
            val doNotLogRequest = action.function.findAnnotation<DoNotLogRequest>()
            val rateLimitAccessLogging = action.function.findAnnotation<RateLimitAccessLogging>()

            return RequestLoggingInterceptor(
                currentRequest = currentRequest,
                currentRequestInformation = currentRequestInformation,
                tracer = tracer,
                logRateLimiter = logRateLimiter,
                rateLimitAccessLogging = rateLimitAccessLogging,
                logResponse = logResponse,
                logRequest = logRequest,
                doNotLogRequest = doNotLogRequest,
                clock = clock,
                deadlineProvider = deadlineProvider,
                exceptionMapperResolver = exceptionMapperResolver,
                actionScopedMarshallerResponseHolder = actionScopedMarshallerResponseHolder,
                actionScopedRequestHolder = actionScopedRequestHolder,
                loggingGsonFactory = loggingGsonFactory,
                additionalMetadata = additionalMetadata,
                apiErrorJsonSerializer = apiErrorJsonSerializer,
                settings = settings,
            )
        }

        companion object {
            // These are provided by Misk and we don't want to log access to them since it's noisy and not useful
            internal val skipList = setOf(
                LivenessCheckAction::livenessCheck.javaMethod,
                ReadinessCheckAction::readinessCheck.javaMethod,
            )
        }
    }
}
