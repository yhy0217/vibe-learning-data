package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import java.util.concurrent.TimeoutException

internal class TimeoutExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
    private val settings: Settings,
) : ExceptionMapper<TimeoutException> {
    override fun toResponse(th: TimeoutException): Response<ResponseBody> =
        timeoutExceptionHttpResponse(
            settings = settings,
            apiErrorJsonSerializer = apiErrorJsonSerializer,
            apiError = ApiException.serviceUnavailable("Timeout").error,
        )
}
