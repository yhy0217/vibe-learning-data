package com.faire.misk.web.exception

import com.faire.api.toGrpcStatus
import com.faire.common.abbreviate
import com.faire.common.safeSubList
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.misk.web.MiskWebExceptionSettings.ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103
import com.faire.proto.data.ApiError
import com.faire.settings.Settings
import com.faire.webserver.HttpMediaTypes
import com.squareup.wire.AnyMessage
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.GrpcErrorResponse
import misk.web.toResponseBody
import okhttp3.Headers.Companion.toHeaders
import org.jetbrains.annotations.VisibleForTesting

/** Keep this in sync with [com.faire.webserver.exception.toResponse] */
internal fun ApiError.toResponse(apiErrorJsonSerializer: ApiErrorJsonSerializer): Response<ResponseBody> {
    val apiErrorJson = apiErrorJsonSerializer.serialize(this)
    return Response(
        body = apiErrorJson.toResponseBody(),
        headers = mapOf(
            // Set Content-Type explicitly so that we know the header value and response body are compatible
            "Content-Type" to HttpMediaTypes.APPLICATION_JSON,
            // don't allow cloudflare or downstream providers to store the response
            "Cache-Control" to "no-store",
        ).toHeaders(),
        statusCode = statusCode!!,
    )
}

internal fun timeoutExceptionHttpResponse(
    settings: Settings,
    apiErrorJsonSerializer: ApiErrorJsonSerializer,
    apiError: ApiError,
): Response<ResponseBody> =
    if (settings.get(ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103)) {
        apiError.toResponse(apiErrorJsonSerializer)
    } else {
        Response("Timeout".toResponseBody(), statusCode = apiError.statusCode!!)
    }

/** Pack [ApiError] into [GrpcErrorResponse.details] which will be serialized as [misk.proto.Status] in the trailer. */
internal fun ApiError.toGrpcResponse(): GrpcErrorResponse {
    // Error details are sent as a base64 encoded trailer (a special kind of header in HTTP/2). Total headers in
    // responses are limited to 8 KB, so truncate potentially large fields in ApiError. Also because of the small size,
    // it is cheap to just copy every time.
    val error = copy(
        entityTokens = entityTokens.safeSubList(0, GrpcErrorLimits.MAX_ENTITY_TOKENS),
        message = message?.abbreviate(GrpcErrorLimits.MAX_MESSAGE_LENGTH),
        localizedMessage = localizedMessage?.abbreviate(GrpcErrorLimits.MAX_MESSAGE_LENGTH),
        debugMessage = debugMessage?.abbreviate(GrpcErrorLimits.MAX_MESSAGE_LENGTH),
    )
    return GrpcErrorResponse(error.toGrpcStatus(), error.statusType, listOf(AnyMessage.pack(error)))
}

@VisibleForTesting
internal object GrpcErrorLimits {
    internal const val MAX_ENTITY_TOKENS = 20
    internal const val MAX_MESSAGE_LENGTH = 1000
}
