package com.faire.misk.logging

import com.faire.core.inject.ActionScopedOptional
import com.faire.webserver.OperationMechanism
import com.faire.webserver.tracers.RequestContextTracer
import com.faire.webserver.url_mapping.UrlBinding
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.DispatchMechanism
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

/**
 * Sets basic request-level context on the MDC.  Also sets tracing headers on the response.
 *
 * This is the counterpart of [com.faire.webserver.logging.RequestContextFilter]. Please keep them in sync.
 *
 * Note: We don't use the Misk default [misk.web.interceptors.RequestLogContextInterceptor], because it has limited
 * customization and does not manage trace spans.
 */
internal class RequestContextInterceptor private constructor(
    private val urlBinding: ActionScopedOptional<UrlBinding>,
    private val requestContextTracer: RequestContextTracer,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val operationMechanism =
            if (chain.action.dispatchMechanism == DispatchMechanism.GRPC) {
                OperationMechanism.GRPC
            } else {
                OperationMechanism.HTTP
            }

        requestContextTracer.withLogging(urlBinding.getOrThrow(), operationMechanism) { responseHeaders ->
            for (header in responseHeaders) {
                chain.httpCall.setResponseHeader(header.key, header.value!!)
            }

            chain.proceed(chain.httpCall)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val urlBinding: ActionScopedOptional<UrlBinding>,
        private val requestContextTracer: RequestContextTracer,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return RequestContextInterceptor(
                urlBinding = urlBinding,
                requestContextTracer = requestContextTracer,
            )
        }
    }
}
