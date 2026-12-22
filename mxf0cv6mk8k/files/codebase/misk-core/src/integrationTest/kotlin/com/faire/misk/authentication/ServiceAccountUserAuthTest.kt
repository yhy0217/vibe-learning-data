package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.data.UserRole
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ServiceAccountUserAuthTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Test
    fun `service account is denied access`() {
        sessionDataProvider.setServiceAccountUser()
        assertThat(endpointInvoker.invoke(ANY_SESSION_PATH).code).isEqualTo(403)
    }

    @Test
    fun `non-service account is allowed access`() {
        sessionDataProvider.setRetailerUser()
        assertThat(endpointInvoker.invoke(ANY_SESSION_PATH).code).isEqualTo(200)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(object : Module by Modules.override(TestMiskCoreModule())
                .with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                            bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
                        }
                    },
                ) {},
            )
            install(WebActionModule.create<TestAction>())
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(ANY_SESSION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            fun anySession(): String = "foo"
        }
    }
}

private const val ANY_SESSION_PATH = "/auth/any-session"
