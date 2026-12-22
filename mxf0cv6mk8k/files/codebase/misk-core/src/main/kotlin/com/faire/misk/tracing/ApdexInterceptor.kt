package com.faire.misk.tracing

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.logging.StatusCodes
import com.faire.misk.web.marshall.MarshallerResponseHolder
import com.faire.priority.Priority
import com.faire.webserver.tracers.ApdexTracer
import com.faire.webserver.url_mapping.UrlBinding
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

/**
 * Apdex (Application Performance Index) helps us track the user experience satisfaction
 * by measuring the response time of the backend service.
 *
 * For more information on Apdex metric:
 * https://docs.datadoghq.com/tracing/guide/configure_an_apdex_for_your_traces_with_datadog_apm/
 */
internal class ApdexInterceptor private constructor(
    private val apdexTracer: ApdexTracer,
    private val urlBinding: ActionScopedOptional<UrlBinding>,
    private val actionScopedPriority: ActionScoped<Priority>,
    private val marshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        val stopwatch = Stopwatch.createStarted()

        try {
            chain.proceed(chain.httpCall)
        } finally {
            val elapsed = stopwatch.elapsed()
            val responseHolder = marshallerResponseHolder.get()
            trace(chain, responseHolder.exceptionalStatusCodes, elapsed)
        }
    }

    private fun trace(chain: NetworkChain, exceptionalStatusCodes: StatusCodes?, elapsed: Duration) {
        try {
            // Note that misk.web.exceptions.ExceptionHandlingInterceptor runs after this interceptor, so at this point
            // "uncaught" exceptions aren't necessarily errors, so we rely on status codes only (either normal or exceptional)
            // in the same way as RequestLoggingInterceptor.
            val statusCode = exceptionalStatusCodes?.http ?: chain.httpCall.statusCode
            apdexTracer.sendMetrics(
                urlBinding = urlBinding.getOrThrow(),
                priority = actionScopedPriority.getIfInScope(),
                hadUncaughtException = false,
                responseStatusCode = statusCode,
                elapsed = elapsed,
            )
        } catch (e: Exception) {
            logger.error(e, "Error recording apdex")
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val apdexTracer: ApdexTracer,
        private val urlBinding: ActionScopedOptional<UrlBinding>,
        private val actionScopedPriority: ActionScoped<Priority>,
        private val marshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = ApdexInterceptor(
            apdexTracer = apdexTracer,
            urlBinding = urlBinding,
            actionScopedPriority = actionScopedPriority,
            marshallerResponseHolder = marshallerResponseHolder,
        )
    }
}
