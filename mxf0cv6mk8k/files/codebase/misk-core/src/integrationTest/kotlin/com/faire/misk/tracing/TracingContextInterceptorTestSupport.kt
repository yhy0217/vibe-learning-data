package com.faire.misk.tracing

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.misk.logging.RequestLoggingInterceptor
import com.faire.misk.logging.TracingContextInterceptor
import datadog.trace.api.DDTags
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.PathParam
import misk.web.Response
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.interceptors.BeforeContentEncoding

internal object TracingContextInterceptorTestPaths {
    internal const val BASE_PATH = "/call/trace"
    internal const val PATH = "/call/trace/{id}"
    internal const val NOT_FOUND_PATH = "/call/trace/not-found"
    internal const val ERROR_PATH = "/call/trace/error"
    internal const val EXCEPTION_PATH = "/call/trace/exception"
}

internal class TracingContextInterceptorTestModule(
    private val successForcing: Boolean,
) : KAbstractModule() {
    override fun configure() {
        install(TestMiskCoreModule(useConcurrentMockTracer = true))
        install(WebActionModule.create<TestRestAction>())
        install(WebActionModule.create<TestGrpcAction>())

        multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<ServletSpanInterceptor.Factory>()
        if (successForcing) {
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class)
                .to<TracingContextInterceptor.SuccessForcingFactory>()
        } else {
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<TracingContextInterceptor.Factory>()
        }

        multibind<NetworkInterceptor.Factory>().to<RequestLoggingInterceptor.Factory>()
    }

    private class ServletSpanInterceptor private constructor(
        private val tracer: Tracer,
    ) : NetworkInterceptor {
        override fun intercept(chain: NetworkChain) {
            val span = tracer.buildSpan("servlet.request")
                .withTag(DDTags.RESOURCE_NAME, "invalid resource name")
                .start()

            val scope = tracer.scopeManager().activate(span)

            try {
                chain.proceed(chain.httpCall)
            } finally {
                span.finish()
                scope.close()
            }
        }

        @Singleton
        class Factory @Inject constructor(
            private val tracer: Tracer,
        ) : NetworkInterceptor.Factory {
            override fun create(action: Action): NetworkInterceptor = ServletSpanInterceptor(tracer = tracer)
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class TestRestAction @Inject constructor() : WebAction {
        private val logger = Logger.getLogger(ProductArea.TEST)

        @Get(TracingContextInterceptorTestPaths.PATH)
        @Unauthenticated
        fun call(
            @PathParam("id") id: String,
        ): Response<String> {
            logger.info("id: $id")
            return Response("Hello, world!")
        }

        @Get(TracingContextInterceptorTestPaths.NOT_FOUND_PATH)
        @Unauthenticated
        fun notFound(): Response<String> {
            return Response("Hello, not found world!", statusCode = 404)
        }

        @Get(TracingContextInterceptorTestPaths.ERROR_PATH)
        @Unauthenticated
        fun error(): Response<String> {
            return Response("unknown error", statusCode = 500)
        }

        @Get(TracingContextInterceptorTestPaths.EXCEPTION_PATH)
        @Unauthenticated
        fun exception(): Response<String> {
            throw Exception("unknown exception")
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
        private val logger = Logger.getLogger(ProductArea.TEST)

        @Unauthenticated
        override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse {
            logger.info("test")

            return GetGrpcTestResponse(
                id = request.id,
                name = request.name,
                active = request.active,
            )
        }
    }
}
