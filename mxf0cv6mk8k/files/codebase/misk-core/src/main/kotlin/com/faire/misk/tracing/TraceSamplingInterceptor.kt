package com.faire.misk.tracing

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.webserver.tracers.SamplingTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

internal class TraceSamplingInterceptor private constructor(
    private val samplingTracer: SamplingTracer,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        try {
            val responseHeaders = samplingTracer.processSamplingHeaders(requestInformationProvider.getOrThrow())

            for (header in responseHeaders) {
                chain.httpCall.setResponseHeader(header.key, header.value)
            }
        } catch (t: Throwable) {
            logger.error(t, "failed to force sample request")
        }

        return chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val samplingTracer: SamplingTracer,
        private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor =
            TraceSamplingInterceptor(
                samplingTracer = samplingTracer,
                requestInformationProvider = requestInformationProvider,
            )
    }
}
