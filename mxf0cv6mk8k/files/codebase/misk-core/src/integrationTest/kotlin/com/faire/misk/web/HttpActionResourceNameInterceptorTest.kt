package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import datadog.trace.api.DDTags
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.security.authz.Unauthenticated
import misk.testing.ConcurrentMockTracer
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.PathParam
import misk.web.Response
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val basePath = "/call/trace"
private const val path = "$basePath/{id}"

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class HttpActionResourceNameInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: ConcurrentMockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `trace span has correct RESOURCE_NAME via HTTP`() {
        endpointInvoker.invoke("$basePath/123")

        assertThat(tracer.take("http.action").tags()).containsEntry(
            DDTags.RESOURCE_NAME,
            "TestRestAction#call",
        )
    }

    @Test
    fun `trace span has correct RESOURCE_NAME via GRPC`() {
        endpointInvoker.invoke("$basePath/jeff")

        assertThat(tracer.take("http.action").tags()).containsEntry(
            DDTags.RESOURCE_NAME,
            "TestRestAction#call/jeff",
        )
    }

    @Test
    fun `RESOURCE_NAME can be set in the handler`() {
        GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
            .GetGrpcTest()
            .executeBlocking(GetGrpcTestRequest(123L, "name", true))

        assertThat(tracer.take("http.action").tags()).containsEntry(
            DDTags.RESOURCE_NAME,
            "TestGrpcAction#GetGrpcTest",
        )
    }

    internal class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule(useConcurrentMockTracer = true))
            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())

            multibind<NetworkInterceptor.Factory>().to<HttpActionResourceNameInterceptor.Factory>()
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class TestRestAction @Inject constructor(
        private val actionScopedResourceNameContainer: ActionScoped<HttpActionResourceNameContainer>,
    ) : WebAction {
        @Get(path)
        @Unauthenticated
        fun call(
            @PathParam("id") id: String,
        ): Response<String> {
            if (id == "jeff") {
                actionScopedResourceNameContainer.get().append("/jeff")
            }
            return Response("Hello world $id!")
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
        @Unauthenticated
        override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse {
            return GetGrpcTestResponse(
                id = request.id,
                name = request.name,
                active = request.active,
            )
        }
    }
}
