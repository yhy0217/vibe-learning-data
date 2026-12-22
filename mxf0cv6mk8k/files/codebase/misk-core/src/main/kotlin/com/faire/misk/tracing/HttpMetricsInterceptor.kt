package com.faire.misk.tracing

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.misk.logging.StatusCodes
import com.faire.misk.logging.toStatusCodes
import com.faire.priority.Priority
import com.faire.webserver.tracers.HttpMetricsTracer
import com.faire.webserver.url_mapping.UrlBinding
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.exceptions.ExceptionMapperResolver

internal class HttpMetricsInterceptor private constructor(
    private val clock: Clock,
    private val httpMetricsTracer: HttpMetricsTracer,
    private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
    private val actionScopedPriority: ActionScoped<Priority>,
    private val exceptionMapperResolver: ExceptionMapperResolver,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        var hadException = false
        val startTime = clock.currentTimeMillis()
        var statusCodes: StatusCodes? = null
        try {
            return chain.proceed(chain.httpCall)
        } catch (e: Exception) {
            statusCodes = e.toStatusCodes(exceptionMapperResolver)
            hadException = true
            throw e
        } finally {
            val elapsedMillis = clock.currentTimeMillis() - startTime
            val statusCode = statusCodes?.http ?: chain.httpCall.statusCode
            val isDarkRead = !chain.httpCall.requestHeaders[RequestInformation.PERF_DARK_READ_HEADER].isNullOrEmpty()

            httpMetricsTracer.sendMetrics(
                urlBinding = actionScopedUrlBinding.getIfInScope(),
                priority = actionScopedPriority.getIfInScope(),
                elapsedMillis = elapsedMillis,
                responseStatusCode = statusCode,
                hadException = hadException,
                isDarkRead = isDarkRead,
            )
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val httpMetricsTracer: HttpMetricsTracer,
        private val clock: Clock,
        private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
        private val actionScopedPriority: ActionScoped<Priority>,
        private val exceptionMapperResolver: ExceptionMapperResolver,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = HttpMetricsInterceptor(
            httpMetricsTracer = httpMetricsTracer,
            clock = clock,
            actionScopedUrlBinding = actionScopedUrlBinding,
            actionScopedPriority = actionScopedPriority,
            exceptionMapperResolver = exceptionMapperResolver,
        )
    }
}
