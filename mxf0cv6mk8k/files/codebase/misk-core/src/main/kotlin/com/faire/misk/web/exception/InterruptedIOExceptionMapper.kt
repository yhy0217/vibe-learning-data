package com.faire.misk.web.exception

import com.faire.api.SiteIsOverloadedException
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.toResponseBody
import java.io.InterruptedIOException

internal class InterruptedIOExceptionMapper @Inject constructor() : ExceptionMapper<InterruptedIOException> {

    override fun toResponse(th: InterruptedIOException): Response<ResponseBody> {
        return Response("Timeout".toResponseBody(), statusCode = SiteIsOverloadedException.STATUS_CODE)
    }
}
