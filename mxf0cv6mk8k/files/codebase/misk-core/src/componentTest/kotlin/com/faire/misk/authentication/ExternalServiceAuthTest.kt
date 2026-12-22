package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceName.BRAZE
import com.faire.core.session.ExternalServiceName.OKTA
import com.faire.core.session.ExternalServiceSession
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ExternalServiceAuthTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @BeforeEach
    fun setup() {
        secretConfigVars.overrideSecret(BackendSecretConfigKey.OKTA_SERVICE_SECRET, "correct")
        secretConfigVars.overrideSecret(BackendSecretConfigKey.BRAZE_API_WEBHOOK_SECRET, "correct")
    }

    @Test
    fun `external service is denied access without shared secret`() {
        assertThat(endpointInvoker.invoke(OKTA_ENDPOINT_PATH, OKTA, "").code).isEqualTo(403)
    }

    @Test
    fun `external service with wrong shared secret is denied access`() {
        assertThat(endpointInvoker.invoke(OKTA_ENDPOINT_PATH, OKTA, "incorrect").code).isEqualTo(403)
    }

    @Test
    fun `external service account is granted access with shared key`() {
        assertThat(endpointInvoker.invoke(OKTA_ENDPOINT_PATH, OKTA, "correct").code).isEqualTo(200)
    }

    @Test
    fun `different service is not granted access with shared key`() {
        assertThat(endpointInvoker.invoke(OKTA_ENDPOINT_PATH, BRAZE, "correct").code).isEqualTo(403)
    }

    @Test
    fun `external service can access unprotected endpoints`() {
        assertThat(endpointInvoker.invoke(OPEN_ENDPOINT_PATH, OKTA, "correct").code).isEqualTo(200)
    }

    @Test
    fun `non-external service cannot access protected endpoints`() {
        assertThat(endpointInvoker.invoke(OKTA_ENDPOINT_PATH).code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(ExternalServiceAuthModule())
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
            @Get(OKTA_ENDPOINT_PATH)
            @ExternalServiceSession(allowedServices = [OKTA])
            fun oktaEndpoint(): String = "okta"

            @Get(OPEN_ENDPOINT_PATH)
            @Unauthenticated
            fun openEndpoint(): String = "open"
        }
    }
}

private const val OKTA_ENDPOINT_PATH = "/test/okta"
private const val OPEN_ENDPOINT_PATH = "/test/open"

private fun TestEndpointInvoker.invoke(path: String, externalServiceName: ExternalServiceName, secret: String): Response {
    val headers = httpHeadersOf("X-IF-EXTERNAL-SERVICE" to "$externalServiceName=$secret")

    return invoke(path, headers = headers)
}
