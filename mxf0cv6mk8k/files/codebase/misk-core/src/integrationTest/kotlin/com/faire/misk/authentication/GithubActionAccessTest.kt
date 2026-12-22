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
@TagProductArea(ProductArea.CI_CD)
internal class GithubActionAccessTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `permission denied by default`() {
        assertThat(endpointInvoker.invoke(GITHUB_ACTIONS_PATH, service = null, user = null).code).isEqualTo(403)
    }

    @Test
    fun `github-actions service has access`() {
        assertThat(endpointInvoker.invoke(GITHUB_ACTIONS_PATH, service = "github-actions", user = null).code).isEqualTo(200)
    }

    @Test
    fun `other services do not have access`() {
        assertThat(endpointInvoker.invoke(GITHUB_ACTIONS_PATH, service = "some-other-service", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(GITHUB_ACTIONS_PATH, service = "pr-bot", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(GITHUB_ACTIONS_PATH, service = "ingress", user = null).code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            install(GithubActionsServiceAuthModule())
        }

        @Singleton
        @TagProductArea(ProductArea.CI_CD)
        class TestAction @Inject constructor() : WebAction {
            @Get(GITHUB_ACTIONS_PATH)
            @GithubActionAccess
            fun githubActionsEndpoint(): String = "github-actions-ok"
        }
    }
}

private const val GITHUB_ACTIONS_PATH = "/auth/github-actions"
