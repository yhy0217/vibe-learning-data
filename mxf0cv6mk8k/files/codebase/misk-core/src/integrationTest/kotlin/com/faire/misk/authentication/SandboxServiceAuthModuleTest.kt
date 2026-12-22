package com.faire.misk.authentication

import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.secret_config_vars.BackendSecretConfigKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class SandboxServiceAuthModuleTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Test
    fun `permission denied by default`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = null, user = null).code).isEqualTo(403)
    }

    @Test
    fun `FAIRE_CI service has access`() {
        secretConfigVars.overrideSecret(BackendSecretConfigKey.FAIRE_CI_SECRET, "correct")
        val headers = httpHeadersOf("X-IF-EXTERNAL-SERVICE" to "FAIRE_CI=correct")

        assertThat(
            endpointInvoker.invoke(
                path = SANDBOX_PATH,
                service = "FAIRE_CI",
                headers = headers,
                user = null,
            ).code,
        ).isEqualTo(200)
    }

    @Test
    fun `pr-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "pr-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `slack-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "slack-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `github-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "github-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `cron-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "cron-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `jira-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "jira-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `mcp-bot service has access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "mcp-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `other services do not have access`() {
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "some-other-service", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(SANDBOX_PATH, service = "ingress", user = null).code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(ExternalServiceAuthModule())
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            install(SandboxServiceAuthModule())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(SANDBOX_PATH)
            @CIAndPRBotAccess
            fun sandboxEndpoint(): String = "sandbox-ok"
        }
    }
}

private const val SANDBOX_PATH = "/auth/sandbox"
