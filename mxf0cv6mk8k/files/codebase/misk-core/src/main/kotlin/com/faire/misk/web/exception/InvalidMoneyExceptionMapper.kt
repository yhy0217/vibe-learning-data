package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.core.money.InvalidMoneyException
import com.faire.misk.common.ApiErrorJsonSerializer
import jakarta.inject.Inject
import misk.web.Response
import misk.web.ResponseBody
import misk.web.exceptions.ExceptionMapper
import misk.web.exceptions.GrpcErrorResponse

/** Map [InvalidMoneyException] to a 400 Bad Request response. */
internal class InvalidMoneyExceptionMapper @Inject constructor(
    private val apiErrorJsonSerializer: ApiErrorJsonSerializer,
) : ExceptionMapper<InvalidMoneyException> {
    override fun toResponse(th: InvalidMoneyException): Response<ResponseBody> {
        return ApiException.badRequest(th.message).error.toResponse(apiErrorJsonSerializer)
    }

    override fun toGrpcResponse(th: InvalidMoneyException): GrpcErrorResponse {
        return ApiException.badRequest(th.message).error.toGrpcResponse()
    }
}
