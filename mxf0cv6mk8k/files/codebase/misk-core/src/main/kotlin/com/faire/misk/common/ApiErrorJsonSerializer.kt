package com.faire.misk.common

import com.faire.proto.data.ApiError
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import jakarta.inject.Inject

private val apiErrorTypeLiteral = object : TypeLiteral<ApiError>() {}

/**
 * Serializes [ApiError] proto to JSON.
 *
 * This is only needed to work around some misk constraint. See [misk.web.exceptions.ExceptionMapper.toResponse].
 * Note that this does not redact any field; [ApiError] should not contain sensitive fields.
 */
internal class ApiErrorJsonSerializer @Inject constructor(
    private val gson: Gson,
) {
    fun serialize(apiError: ApiError): String {
        return gson.toJson(apiError, apiErrorTypeLiteral.type)
    }
}
