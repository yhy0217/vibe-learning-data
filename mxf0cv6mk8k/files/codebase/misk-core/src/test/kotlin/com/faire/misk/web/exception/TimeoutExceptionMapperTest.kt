package com.faire.misk.web.exception

import com.faire.api.ApiException
import com.faire.api.ServiceUnavailableException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.misk.web.MiskWebExceptionSettings
import com.faire.misk.web.MiskWebExceptionSettings.ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103
import com.faire.settings.FakeSettings
import com.google.gson.Gson
import com.google.gson.JsonParser
import misk.web.Response
import misk.web.ResponseBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeoutException

@TagProductArea(ProductArea.WEBSERVER)
internal class TimeoutExceptionMapperTest {
    private val apiErrorJsonSerializer = ApiErrorJsonSerializer(Gson())
    private val settings = FakeSettings.create(definitions = setOf(MiskWebExceptionSettings))
    private val mapper = TimeoutExceptionMapper(apiErrorJsonSerializer, settings)

    @Test
    fun `maps TimeoutException to JSON ApiError with status 503 when setting is enabled`() {
        val expectedError = ApiException.serviceUnavailable("Timeout").error
        val response = mapper.toResponse(TimeoutException("Test TimeoutException"))
        val body = response.bodyUtf8()

        with(response) {
            assertThat(statusCode).isEqualTo(ServiceUnavailableException.STATUS_CODE)
            assertThat(headers["Content-Type"]).contains("application/json")
            assertThat(headers["Cache-Control"]).isEqualTo("no-store")
        }
        assertThat(body).isNotEqualTo("Timeout")
        assertThat(body).isEqualTo(apiErrorJsonSerializer.serialize(expectedError))

        val json = JsonParser.parseString(body).asJsonObject
        with(json) {
            assertThat(get("statusCode").asInt).isEqualTo(ServiceUnavailableException.STATUS_CODE)
            assertThat(get("message").asString).isEqualTo("Timeout")
            assertThat(get("statusType").asString).isEqualTo(expectedError.statusType)
        }
    }

    @Test
    fun `maps TimeoutException to plaintext Timeout with status 503 when setting is disabled`() {
        settings.writeSingleValue(ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103, false)

        val response = mapper.toResponse(TimeoutException("Test TimeoutException"))
        with(response) {
            assertThat(statusCode).isEqualTo(ServiceUnavailableException.STATUS_CODE)
            assertThat(headers["Content-Type"]).isNull()
        }
        assertThat(response.bodyUtf8()).isEqualTo("Timeout")
    }
}

private fun Response<ResponseBody>.bodyUtf8(): String {
    val buffer = Buffer()
    body.writeTo(buffer)
    return buffer.readUtf8()
}
