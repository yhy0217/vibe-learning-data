package com.faire.misk.web

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.PathParam
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class MiskTokenPathParamTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `tokens can be used as path parameters`() {
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/foo/p_123",
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("p_123")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(MiskCommonWireFilterModule())
            install(TestMiskCoreModule())

            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get("/foo/{token}")
            @Unauthenticated
            fun tokenPathParam(@PathParam("token") token: Token<PRODUCT>): String {
                return token.id
            }
        }
    }
}
