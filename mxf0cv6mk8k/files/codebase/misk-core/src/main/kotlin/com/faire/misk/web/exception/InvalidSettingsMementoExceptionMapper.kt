package com.faire.misk.web.exception

import com.faire.settings.InvalidSettingsMementoException
import com.faire.webserver.ExtraHttpHeaders.CLIENT_RELOAD_HEADER
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.toResponseBody
import okhttp3.Headers
import java.net.HttpURLConnection

internal class InvalidSettingsMementoExceptionMapper @Inject constructor() :
    ExceptionMapper<InvalidSettingsMementoException> {

    override fun toResponse(th: InvalidSettingsMementoException): Response<ResponseBody> {
        val message = th.message ?: ""

        return Response(
            body = message.toResponseBody(),
            headers = Headers.headersOf(CLIENT_RELOAD_HEADER, "invalidSettingsMemento"),
            statusCode = HttpURLConnection.HTTP_CONFLICT,
        )
    }
}
