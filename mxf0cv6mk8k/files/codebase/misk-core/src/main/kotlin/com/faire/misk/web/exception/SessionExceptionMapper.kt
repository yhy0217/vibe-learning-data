package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.api.SessionException
import com.faire.misk.common.ApiErrorJsonSerializer
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse
import org.slf4j.event.Level

internal class SessionExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
) : ExceptionMapper<SessionException> {

    override fun toGrpcResponse(th: SessionException): GrpcErrorResponse {
        return ApiException.forbidden(th.message).error.toGrpcResponse()
    }

    override fun toResponse(th: SessionException): Response<ResponseBody> {
        return ApiException.forbidden(th.message).error.toResponse(apiErrorJsonSerializer)
    }

    override fun loggingLevel(th: SessionException): Level {
        return Level.WARN
    }
}
