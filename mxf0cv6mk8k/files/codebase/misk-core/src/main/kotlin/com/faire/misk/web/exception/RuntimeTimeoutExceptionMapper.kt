package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.api.RuntimeTimeoutException
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper

internal class RuntimeTimeoutExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
    private val settings: Settings,
) : ExceptionMapper<RuntimeTimeoutException> {
    override fun toResponse(th: RuntimeTimeoutException): Response<ResponseBody> =
        timeoutExceptionHttpResponse(
            settings = settings,
            apiErrorJsonSerializer = apiErrorJsonSerializer,
            apiError = ApiException.siteIsOverloaded("Timeout").error,
        )
}
