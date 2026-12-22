package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.ServiceAccount
import com.faire.core.http.InternalServicesUtils.SERVICE_HEADER
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class ServiceAccountBypassRequestInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Test
    fun `service accounts not in bypass list are blocked`() {
        sessionDataProvider.setServiceAccountUser("other")
        val response = endpointInvoker.invoke(
            path = "/hello",
            headers = httpHeadersOf(SERVICE_HEADER to "any-service"),
        )
        assertThat(response.code).isEqualTo(403)
    }

    @Test
    fun `ai-tools bypass`() {
        sessionDataProvider.setServiceAccountUser(ServiceAccount.AI_TOOLS.name)
        val response = endpointInvoker.invoke(
            path = "/hello",
            headers = httpHeadersOf(SERVICE_HEADER to "any-service"),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("world")
    }

    @Test
    fun `ai-tools-faire-workers bypass`() {
        sessionDataProvider.setServiceAccountUser(ServiceAccount.AI_TOOLS_FAIRE_WORKERS.name)
        val response = endpointInvoker.invoke(
            path = "/hello",
            headers = httpHeadersOf(SERVICE_HEADER to "any-service"),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("world")
    }

    @Test
    fun `Search Evaluation Tool service account bypass`() {
        sessionDataProvider.setServiceAccountUser(ServiceAccount.SEARCH_EVALUATION_TOOLS.name)
        val response = endpointInvoker.invoke(
            path = "/hello",
            headers = httpHeadersOf(SERVICE_HEADER to "any-service"),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("world")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                object : Module by Modules.override(TestMiskCoreModule())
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
            multibind<NetworkInterceptor.Factory>().to<ServiceAccountSessionAuthorizationInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @AnyServiceAccess
            @Get("/hello")
            fun hello(): String = "world"
        }
    }
}
