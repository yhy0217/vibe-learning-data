package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.abbreviate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.proto.data.ApiError
import com.google.gson.Gson
import com.squareup.wire.GrpcStatus
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ERROR_MESSAGE = "foo not found"

@TagProductArea(ProductArea.WEBSERVER)
internal class ApiExceptionExtensionsTest {
    @Test
    fun `toResponse sets application json Content-Type and no-store Cache-Control`() {
        val serializer = ApiErrorJsonSerializer(Gson())
        val apiError = ApiException.notFound(message = ERROR_MESSAGE).error

        val response = apiError.toResponse(serializer)

        val buffer = Buffer()
        response.body.writeTo(buffer)
        with(response) {
            assertThat(statusCode).isEqualTo(404)
            assertThat(headers.toList()).containsExactly(
                "Content-Type" to "application/json",
                "Cache-Control" to "no-store",
            )
        }
        assertThat(buffer.readUtf8()).isEqualTo(serializer.serialize(apiError))
    }

    @Test
    fun grpcResponse() {
        val entityToken = Token.generate<PRODUCT>()
        val exception = ApiException.notFound(message = "foo not found", entityToken = entityToken)
        with(exception.error.toGrpcResponse()) {
            assertThat(status).isEqualTo(GrpcStatus.NOT_FOUND)
            assertThat(message).isEqualTo("Not Found")
            assertThat(details).hasSize(1)
            // Throws if type is incorrect; use let to make sure no ambiguity in namespace.
            details[0].unpack(ApiError.ADAPTER).let { apiError ->
                assertThat(apiError.entityToken).isEqualTo(entityToken.id)
                assertThat(apiError.message).isEqualTo("foo not found")
                assertThat(apiError.statusCode).isEqualTo(404)
            }
        }
    }

    @Test
    fun `grpcResponse truncates big ApiError`() {
        val longStr = "A".repeat(GrpcErrorLimits.MAX_MESSAGE_LENGTH + 1)
        val exception = ApiException.notFound(
            entityTokens = List(GrpcErrorLimits.MAX_ENTITY_TOKENS + 1) { Token.generate<PRODUCT>() },
            message = longStr,
        )
        with(exception.error.toGrpcResponse().details[0].unpack((ApiError.ADAPTER))) {
            assertThat(message).isEqualTo(longStr.abbreviate(GrpcErrorLimits.MAX_MESSAGE_LENGTH))
            assertThat(entityTokens).hasSize(GrpcErrorLimits.MAX_ENTITY_TOKENS)
        }
    }
}
