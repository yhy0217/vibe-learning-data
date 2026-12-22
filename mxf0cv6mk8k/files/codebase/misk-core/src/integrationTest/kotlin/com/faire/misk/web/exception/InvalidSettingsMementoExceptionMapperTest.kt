package com.faire.misk.web.exception

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskWebActionsModule
import com.faire.misk.TestMiskWebActionsModule.Companion.STRING_PATH
import com.faire.misk.TestMiskWebActionsModule.Companion.THROW_INVALID_MEMENTO_PATH
import com.faire.webserver.ExtraHttpHeaders.CLIENT_RELOAD_HEADER
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class InvalidSettingsMementoExceptionMapperTest {
    @MiskTestModule
    private val module = TestMiskWebActionsModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun responseCodes() {
        val response = endpointInvoker.invoke(path = THROW_INVALID_MEMENTO_PATH)
        with(response) {
            assertThat(code).isEqualTo(409)
            assertThat(body.string()).isEqualTo("Invalid client settings memento")
            assertThat(headers[CLIENT_RELOAD_HEADER]).isEqualTo("invalidSettingsMemento")
        }
    }

    @Test
    fun `doesn't affect successful calls`() {
        val response = endpointInvoker.invoke(path = STRING_PATH)
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("foo")
    }
}
