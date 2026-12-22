package com.faire.misk.web.exception

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.InvalidSettingsMementoException
import com.faire.webserver.ExtraHttpHeaders.CLIENT_RELOAD_HEADER
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEBSERVER)
internal class InvalidSettingsMementoExceptionMapperUnitTest {
    private val mapper = InvalidSettingsMementoExceptionMapper()

    @Test
    fun `maps InvalidSettingsMementoException to 409 Conflict with client reload header`() {
        val response = mapper.toResponse(InvalidSettingsMementoException())

        val buffer = Buffer()
        response.body.writeTo(buffer)
        with(response) {
            assertThat(statusCode).isEqualTo(409)
            assertThat(headers.toList()).containsExactly(CLIENT_RELOAD_HEADER to "invalidSettingsMemento")
        }
        assertThat(buffer.readUtf8()).isEqualTo("Invalid client settings memento")
    }
}
