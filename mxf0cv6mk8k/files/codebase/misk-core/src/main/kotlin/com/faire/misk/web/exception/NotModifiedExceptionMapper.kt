package com.faire.misk.web.exception

import com.faire.api.NotModifiedException
import com.faire.core.session.RequestInformation.Companion.REQUEST_ID_HEADER
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.toResponseBody
import okhttp3.Headers

internal class NotModifiedExceptionMapper @Inject constructor() : ExceptionMapper<NotModifiedException> {
    override fun toResponse(th: NotModifiedException): Response<ResponseBody> {
        val headers = if (th.requestId.isNullOrBlank()) {
            Headers.headersOf()
        } else {
            Headers.headersOf(REQUEST_ID_HEADER, th.requestId!!)
        }
        return Response("".toResponseBody(), headers, statusCode = 304)
    }
}
