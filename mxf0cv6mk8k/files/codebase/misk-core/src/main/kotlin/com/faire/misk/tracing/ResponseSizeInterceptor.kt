package com.faire.misk.tracing

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.tracers.ResponseSizeTracer
import com.faire.webserver.url_mapping.UrlBinding
import com.google.common.io.CountingOutputStream
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import okhttp3.MediaType
import okio.buffer
import okio.sink

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

internal class ResponseSizeInterceptor private constructor(
    private val responseSizeTracer: ResponseSizeTracer,
    private val urlBinding: ActionScopedOptional<UrlBinding>,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        val responseBody = chain.httpCall.takeResponseBody()
        if (responseBody == null) {
            // Ignore the situations where responseBody is null.
            // E.g., it's null if this is a websocket connection.
            chain.proceed(chain.httpCall)
            return
        }

        val out = CountingOutputStream(responseBody.outputStream())
        val buffer = out.sink().buffer()
        chain.httpCall.putResponseBody(buffer)

        chain.proceed(chain.httpCall)

        try {
            val urlBinding = urlBinding.getOrThrow()
            val path = urlBinding.templatedPath
            val method = urlBinding.httpMethod
            val status = chain.httpCall.statusCode
            val mediaType = chain.action.responseContentType?.mediaType()
            val sizeBytes = out.count

            responseSizeTracer.sendMetrics(
                path = path,
                method = method,
                status = status,
                mediaType = mediaType,
                sizeBytes = sizeBytes,
            )
        } catch (e: Exception) {
            logger.error(e, "Error recording response size")
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val responseSizeTracer: ResponseSizeTracer,
        private val urlBinding: ActionScopedOptional<UrlBinding>,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = ResponseSizeInterceptor(
            responseSizeTracer = responseSizeTracer,
            urlBinding = urlBinding,
        )
    }
}

// To be consistent with monolith, do not include charset, etc.
private fun MediaType.mediaType(): String = "$type/$subtype"
