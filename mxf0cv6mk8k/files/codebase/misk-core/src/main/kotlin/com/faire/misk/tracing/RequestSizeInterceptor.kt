package com.faire.misk.tracing

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.logging.StatusCodes
import com.faire.misk.logging.toStatusCodes
import com.faire.webserver.tracers.RequestSizeTracer
import com.faire.webserver.url_mapping.UrlBinding
import com.google.common.io.CountingInputStream
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.exceptions.ExceptionMapperResolver
import okio.buffer
import okio.source

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

internal class RequestSizeInterceptor private constructor(
    private val requestSizeTracer: RequestSizeTracer,
    private val urlBinding: ActionScopedOptional<UrlBinding>,
    private val exceptionMapperResolver: ExceptionMapperResolver,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        val requestBody = chain.httpCall.takeRequestBody()
        if (requestBody == null) {
            // Ignore the situations where requestBody is null.
            // E.g., it's null if this is a websocket connection.
            chain.proceed(chain.httpCall)
            return
        }

        var statusCodes: StatusCodes? = null
        val out = CountingInputStream(requestBody.inputStream())
        val buffer = out.source().buffer()
        chain.httpCall.putRequestBody(buffer)

        try {
            chain.proceed(chain.httpCall)
        } catch (e: Exception) {
            statusCodes = e.toStatusCodes(exceptionMapperResolver)
            throw e
        } finally {
            try {
                val urlBinding = urlBinding.getOrThrow()
                val path = urlBinding.templatedPath
                val method = urlBinding.httpMethod
                val status = statusCodes?.http ?: chain.httpCall.statusCode
                val sizeBytes = out.count

                requestSizeTracer.sendMetrics(
                    path = path,
                    method = method,
                    status = status,
                    sizeBytes = sizeBytes,
                )
            } catch (e: Exception) {
                logger.error(e, "Error recording request size")
            }
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val requestSizeTracer: RequestSizeTracer,
        private val urlBinding: ActionScopedOptional<UrlBinding>,
        private val exceptionMapperResolver: ExceptionMapperResolver,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = RequestSizeInterceptor(
            requestSizeTracer = requestSizeTracer,
            urlBinding = urlBinding,
            exceptionMapperResolver = exceptionMapperResolver,
        )
    }
}
