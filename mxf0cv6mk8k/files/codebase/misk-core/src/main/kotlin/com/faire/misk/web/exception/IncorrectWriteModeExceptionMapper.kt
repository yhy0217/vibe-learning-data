package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.api.IncorrectWriteModeException
import com.faire.misk.common.ApiErrorJsonSerializer
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse
import org.slf4j.event.Level

internal class IncorrectWriteModeExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
) : ExceptionMapper<IncorrectWriteModeException> {
    override fun toGrpcResponse(th: IncorrectWriteModeException): GrpcErrorResponse =
        ApiException.forbidden(th.message).error.toGrpcResponse()

    override fun toResponse(th: IncorrectWriteModeException): Response<ResponseBody> =
        ApiException.forbidden(th.message).error.toResponse(apiErrorJsonSerializer)

    override fun loggingLevel(th: IncorrectWriteModeException): Level = Level.WARN
}
