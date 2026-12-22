package com.faire.misk.authentication

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

/**
 * The [CrossEnvSignedRequestsAuthenticator] verifies that the incoming request is authenticated by using the signing
 * secret for this environment and cross-checking it against the incoming request's header with a signature.
 */
internal class CrossEnvSignedRequestsAuthenticator @Inject constructor(
    private val crossEnvRequestSigner: CrossEnvRequestSigner,
    private val currentHttpCall: ActionScoped<HttpCall>,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val httpCall = currentHttpCall.get()
        val expectedSignature = httpCall.requestHeaders[CrossEnvRequestSigner.HEADER_NAME] ?: return null

        val hasValidSignature = try {
            // As of 2025-04-11, HttpCall.asOkHttpRequest() is destructive and removes the body from the request. We could
            // put it back in if we have it handy, but it's a buffer that consumes data that gets read. The copy provided by
            // the peek() method is also consumed if the *original* buffer is read.
            // So we'll take the body out, make a copy, shove the copy back in, let asOkHttpRequest() do what it wants, and
            // then put the original back in again if we need to later.
            val requestBody = httpCall.takeRequestBody()
            val spareRequestBody = requestBody?.peek()
            if (spareRequestBody != null) {
                httpCall.putRequestBody(spareRequestBody)
            }

            val valid = crossEnvRequestSigner.isSignatureValid(httpCall.asOkHttpRequest(), expectedSignature)

            // If the body is now empty & it wasn't before, put the original back where it should be so that other
            // interceptors and the endpoint handler have it available.
            if (httpCall.takeRequestBody() == null && requestBody != null) {
                httpCall.putRequestBody(requestBody)
            }

            valid
        } catch (e: Exception) {
            logger.error(e, "Encountered exception validating cross env request signature")
            return null
        }
        if (!hasValidSignature) {
            logger.warn("Cross-environment request failed to authenticate, signature is incorrect")
            return null
        }

        return MiskCaller(
            service = CROSS_ENV_SERVICE_NAME,
            user = null,
            capabilities = setOf(),
        )
    }

    companion object {
        const val CROSS_ENV_SERVICE_NAME = "cross-env-faire-app"
    }
}
