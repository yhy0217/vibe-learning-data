package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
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
internal class PRBotAccessTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `permission denied by default`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = null, user = null).code).isEqualTo(403)
    }

    @Test
    fun `pr-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "pr-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `slack-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "slack-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `github-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "github-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `cron-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "cron-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `jira-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "jira-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `mcp-bot service has access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "mcp-bot", user = null).code).isEqualTo(200)
    }

    @Test
    fun `other services do not have access`() {
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "some-other-service", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(PRBOT_PATH, service = "ingress", user = null).code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            install(PRBotServiceAuthModule())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PRBOT_PATH)
            @PRBotAccess
            fun prBotEndpoint(): String = "prbot-ok"
        }
    }
}

private const val PRBOT_PATH = "/auth/prbot"
