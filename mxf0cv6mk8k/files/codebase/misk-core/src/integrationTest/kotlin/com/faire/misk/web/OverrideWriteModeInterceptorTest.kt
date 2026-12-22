package com.faire.misk.web

import com.faire.core.context.WriteModeContext
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.webserver.OverrideWriteMode
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WRITE_MODE_ENFORCEMENT)
internal class OverrideWriteModeInterceptorTest {
    @Suppress("unused")
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `endpoint with no OverrideWriteMode annotation does not override WriteMode`() {
        with(endpointInvoker.invoke(NO_OVERRIDE_PATH)) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo(WriteMode.WRITE_MODE_UNKNOWN.name)
        }
    }

    @Test
    fun `endpoint with WRITE_MODE_RW override returns WRITE_MODE_RW`() {
        with(endpointInvoker.invoke(OVERRIDE_RW_PATH)) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo(WriteMode.WRITE_MODE_RW.name)
        }
    }

    @Test
    fun `endpoint with WRITE_MODE_RO override returns WRITE_MODE_RO`() {
        with(endpointInvoker.invoke(OVERRIDE_RO_PATH)) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo(WriteMode.WRITE_MODE_RO.name)
        }
    }

    @Test
    fun `endpoint with WRITE_MODE_UNKNOWN override returns WRITE_MODE_UNKNOWN`() {
        with(endpointInvoker.invoke(OVERRIDE_UNKNOWN_PATH)) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo(WriteMode.WRITE_MODE_UNKNOWN.name)
        }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            multibind<NetworkInterceptor.Factory>().to<OverrideWriteModeInterceptor.Factory>()
        }

        @Singleton
        @Suppress("unused")
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor(
            private val writeModeContext: ActionScoped<WriteModeContext>,
        ) : WebAction {
            @Get(NO_OVERRIDE_PATH)
            @Unauthenticated
            fun noOverride(): String = getResponse()

            @Get(OVERRIDE_RW_PATH)
            @Unauthenticated
            @OverrideWriteMode(WriteMode.WRITE_MODE_RW)
            fun overrideRw(): String = getResponse()

            @Get(OVERRIDE_RO_PATH)
            @Unauthenticated
            @OverrideWriteMode(WriteMode.WRITE_MODE_RO)
            fun overrideRo(): String = getResponse()

            @Get(OVERRIDE_UNKNOWN_PATH)
            @Unauthenticated
            @OverrideWriteMode(WriteMode.WRITE_MODE_UNKNOWN)
            fun overrideUnknown(): String = getResponse()

            private fun getResponse(): String = writeModeContext.get().value.toString()
        }
    }
}

private const val NO_OVERRIDE_PATH = "/no-override"
private const val OVERRIDE_RW_PATH = "/override-rw"
private const val OVERRIDE_RO_PATH = "/override-ro"
private const val OVERRIDE_UNKNOWN_PATH = "/override-unknown"
