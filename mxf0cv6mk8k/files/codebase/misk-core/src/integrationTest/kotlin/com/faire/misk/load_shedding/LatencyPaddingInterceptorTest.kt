package com.faire.misk.load_shedding

import com.faire.common.TestRandoms
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.LatencyAdder
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

private const val PATH = "/call/endpoint"

// Using a semaphore to ensure that the metrics are being retrieved AFTER we increment them in LatencyPaddingFilter
private val semaphore = Semaphore(0)

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class LatencyPaddingInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `pod level testing adds latency and trace entry`() {
        runTest {
            val response = endpointInvoker.invoke(PATH)
            assertThat(response.code).isEqualTo(200)
        }
    }

    @Test
    fun `intercept - given a valid grpc call, should intercept and trace as expected`() {
        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)
        val expectedResponse = GetGrpcTestResponse(123L, "name", true)

        runTest {
            val call = client.GetGrpcTest()
            val response = call.executeBlocking(request)
            assertThat(response).isEqualTo(expectedResponse)
        }
    }

    private fun runTest(call: () -> Unit) {
        randoms.reset()

        val updatedPercentiles = """
      {
        "p50": 10,
        "p75": 50,
        "p90": 100,
        "p95": 300,
        "p99": 700
      }
        """.trimIndent()

        configVars.overrideConfigValue(
            BackendConfigKey.LATENCY_PADDING_SLEEP_TIME_PERCENTILES_MS,
            updatedPercentiles,
        )

        configVars.overrideConfigValue(
            BackendConfigKey.LOAD_SHEDDING_POD_TESTING_NAME,
            configVars.getString(CoreConfigKey.POD_NAME),
        )

        val currentTime = clock.currentTimeMillis()
        val sleepTimeP90 = 100L

        randoms.enqueueNextDoubleValues(0.8)
        randoms.enqueueNextLongValues(sleepTimeP90 / 2)

        call()

        waitOnLatestRequestHandler {
            assertThat(currentTime + sleepTimeP90).isEqualTo(clock.currentTimeMillis())

            val span = tracer.finishedSpans().last { it.operationName() == LatencyAdder.LATENCY_PADDING_OPERATION_NAME }
            val tags = span.tags()
            assertThat(tags).containsEntry(LatencyAdder.TAG_LATENCY_PADDING, 100L)
        }

        val sleepTimeP95 = 300L
        randoms.enqueueNextDoubleValues(0.95)
        randoms.enqueueNextLongValues(sleepTimeP95 / 2)

        call()

        waitOnLatestRequestHandler {
            assertThat(currentTime + sleepTimeP90 + sleepTimeP95).isEqualTo(clock.currentTimeMillis())

            val span = tracer.finishedSpans().last { it.operationName() == LatencyAdder.LATENCY_PADDING_OPERATION_NAME }
            val tags = span.tags()
            assertThat(tags).containsEntry(LatencyAdder.TAG_LATENCY_PADDING, 300L)
        }
    }

    /** Ensure all Jetty filters to the point of this ones execution are done. */
    private fun waitOnLatestRequestHandler(code: () -> Unit) {
        semaphore.tryAcquire(1500, TimeUnit.MILLISECONDS)
        code()
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())

            multibind<NetworkInterceptor.Factory>().to<LocalTestInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<LatencyPaddingInterceptor.Factory>()

            install(WebActionModule.create<TestRestAction>())
            install(WebActionModule.create<TestGrpcAction>())
        }

        class LocalTestInterceptor private constructor() : NetworkInterceptor {

            override fun intercept(chain: NetworkChain) {
                chain.proceed(chain.httpCall)
                semaphore.release()
            }

            @Singleton
            class Factory @Inject constructor() : NetworkInterceptor.Factory {

                override fun create(action: Action): NetworkInterceptor = LocalTestInterceptor()
            }
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(PATH)
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            fun call(): String = "Hello, world"
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestGrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
            @EndpointPriority(priority = Priority.EXTRA_LOW)
            @Unauthenticated
            override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse =
                GetGrpcTestResponse(
                    id = request.id,
                    name = request.name,
                    active = request.active,
                )
        }
    }
}
