package com.faire.misk.web.exception

import com.faire.core.session.mfa.MfaRequiredException
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.webserver.ExtraHttpHeaders.MISSING_MFA_HEADER
import com.faire.webserver.exception.ServiceExceptionConverter
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.web.HttpCall
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse
import org.slf4j.event.Level

internal class MfaRequiredExceptionMapper @Inject constructor(
    private val serviceExceptionConverter: ServiceExceptionConverter,
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
    private val currentHttpCall: ActionScoped<HttpCall>,
) : ExceptionMapper<MfaRequiredException> {
    override fun toResponse(th: MfaRequiredException): Response<ResponseBody> {
        val response = serviceExceptionConverter.toApiError(th).toResponse(apiErrorJsonSerializer)
        return Response(
            body = response.body,
            headers = response.headers.newBuilder().add(MISSING_MFA_HEADER, th.action.name).build(),
            statusCode = response.statusCode,
        )
    }

    override fun toGrpcResponse(th: MfaRequiredException): GrpcErrorResponse {
        currentHttpCall.get().setResponseHeader(MISSING_MFA_HEADER, th.action.name)
        return serviceExceptionConverter.toApiError(th).toGrpcResponse()
    }

    override fun loggingLevel(th: MfaRequiredException): Level = Level.INFO
}
