package com.faire.misk.web.exception

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskWebActionsModule
import com.faire.misk.TestMiskWebActionsModule.Companion.EMPTY_RESPONSE_EXCEPTION_PATH
import com.faire.misk.TestMiskWebActionsModule.Companion.STRING_PATH
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class EmptyResponseExceptionTest {
    @MiskTestModule
    private val module = TestMiskWebActionsModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun responseCodes() {
        val response = endpointInvoker.invoke(path = EMPTY_RESPONSE_EXCEPTION_PATH)
        assertThat(response.code).isEqualTo(204)
        assertThat(response.body.string()).isEqualTo("")
    }

    @Test
    fun `doesn't affect successful calls`() {
        val response = endpointInvoker.invoke(path = STRING_PATH)
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("foo")
    }
}
