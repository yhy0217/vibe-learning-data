package com.faire.misk.web.exception

import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.toResponseBody
import org.slf4j.event.Level

internal class EmptyResponseExceptionMapper @Inject constructor() : ExceptionMapper<EmptyResponseException> {
    override fun toResponse(th: EmptyResponseException): Response<ResponseBody> {
        return Response("".toResponseBody(), statusCode = 204)
    }

    override fun loggingLevel(th: EmptyResponseException): Level {
        return Level.INFO
    }
}
