package com.faire.misk.web.marshall

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class CsvMarshallerTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `csv marshals properly`() {
        val response = endpointInvoker.invoke(PATH)
        assertThat(response.message).isEqualTo("OK")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(CsvMarshallerModule)
            install(CsvUnmarshallerModule)
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            bind<ServiceName>().toInstance(ServiceName(SERVICE_NAME))
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PATH)
            @Unauthenticated
            @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
            fun triggerMarshalCsv(): Buffer {
                val buffer = Buffer()

                buffer.writeUtf8(
                    listOf(
                        listOf("test1", "test2"),
                        listOf("value1", "value2"),
                    ).joinToString("\n") { it.joinToString(",") },
                )

                return buffer
            }
        }
    }
}

private const val SERVICE_NAME = "test-service"
private const val PATH = "/path"
