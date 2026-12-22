package com.faire.misk.web

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.HeaderValidatorUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import okio.Buffer

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

/**
 * Misk implementation for the HeaderValidatorFilter, which rejects requests with non-ASCII characters in headers
 * except user-agent.
 */
internal class HeaderValidatorInterceptor private constructor(
    private val headerValidatorUtils: HeaderValidatorUtils,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val requestHeaders = chain.httpCall.requestHeaders
        val filteredHeaderNames = headerValidatorUtils.getFilteredHeaderNames(requestHeaders.names().asSequence())

        for (headerName in filteredHeaderNames) {
            for (headerValue in requestHeaders.values(headerName)) {
                val validationResult = headerValidatorUtils.validate(headerValue)
                if (!validationResult.isValid) {
                    // Do not log headerValue as it may contain sensitive value.
                    logger.warn("Invalid header in HTTP request: $headerName contains non-ASCII characters")
                    chain.sendError(400, "Invalid header: $headerName")
                    return
                }
            }
        }

        chain.proceed(chain.httpCall)
    }

    private fun NetworkChain.sendError(statusCode: Int, errorMessage: String) {
        httpCall.setStatusCodes(statusCode, statusCode)

        val sink = httpCall.takeResponseBody() ?: Buffer()
        httpCall.putResponseBody(sink.writeUtf8(errorMessage).buffer)
        sink.close()
    }

    /**
     * Factory for the above class
     */
    @Singleton
    internal class Factory @Inject constructor(
        private val headerValidatorUtils: HeaderValidatorUtils,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor =
            HeaderValidatorInterceptor(headerValidatorUtils)
    }
}
