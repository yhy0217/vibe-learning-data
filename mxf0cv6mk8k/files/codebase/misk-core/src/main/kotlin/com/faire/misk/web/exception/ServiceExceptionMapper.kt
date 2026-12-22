package com.faire.misk.web.exception

import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.service.ServiceException
import com.faire.webserver.exception.ServiceExceptionConverter
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse

internal class ServiceExceptionMapper @Inject constructor(
    private val serviceExceptionConverter: ServiceExceptionConverter,
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
) : ExceptionMapper<ServiceException> {

    override fun toGrpcResponse(th: ServiceException): GrpcErrorResponse {
        val apiError = serviceExceptionConverter.toApiError(th)
        return apiError.toGrpcResponse()
    }

    override fun toResponse(th: ServiceException): Response<ResponseBody> {
        val apiError = serviceExceptionConverter.toApiError(th)
        return apiError.toResponse(apiErrorJsonSerializer)
    }
}
