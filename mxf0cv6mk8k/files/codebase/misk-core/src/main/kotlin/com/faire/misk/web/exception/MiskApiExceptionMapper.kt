package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.misk.common.ApiErrorJsonSerializer
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse
import org.slf4j.event.Level

internal class MiskApiExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
) : ExceptionMapper<ApiException> {
    override fun toResponse(th: ApiException): Response<ResponseBody> {
        return th.error.toResponse(apiErrorJsonSerializer)
    }

    override fun toGrpcResponse(th: ApiException): GrpcErrorResponse {
        return th.error.toGrpcResponse()
    }

    override fun loggingLevel(th: ApiException): Level {
        // TODO(jeff) - Change this to DEBUG after we ensure the exceptions are in the RequestLoggingInterceptor message
        return Level.INFO
    }
}
