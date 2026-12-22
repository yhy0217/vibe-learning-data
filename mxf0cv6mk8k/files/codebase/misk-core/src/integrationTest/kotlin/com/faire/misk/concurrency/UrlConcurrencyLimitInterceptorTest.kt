package com.faire.misk.concurrency

import com.faire.api.ApiException
import com.faire.api.LoadSheddingException
import com.faire.common.toDatadogCompatiblePath
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.UnsafeMetricLabel
import com.faire.metrics.model.TypedMetric
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.concurrency.UrlConcurrencyLimitInterceptorTest.CompletionBlockingInterceptor
import com.faire.misk.concurrency.UrlConcurrencyLimitInterceptorTest.RequestEntryBlockingInterceptor
import com.faire.misk.concurrency.UrlConcurrencyLimitInterceptorTest.RequestExitBlockingInterceptor
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.webserver.concurrency.OperationConcurrencyLimiter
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
import misk.web.WebServerTestingModule.Companion.TESTING_WEB_CONFIG
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import misk.web.jetty.MeasuredThreadPool
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class UrlConcurrencyLimitInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var threadPool: MeasuredThreadPool

    @BeforeEach
    fun setup() {
        configVars.overrideConfigValue(BackendConfigKey.CONCURRENCY_LIMIT_FILTERS_ENDPOINT_TRACKING_ENABLED, "true")

        val endpointLimitPercent = ENDPOINT_CONCURRENCY_LIMIT * 100 / threadPool.maxPoolSize()

        configVars.overrideConfigValue(
            BackendConfigKey.CONCURRENCY_LIMIT_MAX_ENDPOINT_REQUESTS_PERCENT,
            endpointLimitPercent.toString(),
        )
    }

    @AfterEach
    fun tearDown() {
        requestEntryBlockingInterceptor.releaseRequests()
        completionBlockingInterceptor.waitForCompletion()
    }

    @Test
    fun `requests through endpoints are terminated or allowed based on concurrency limit`() {
        testLimiter(limiterEnabled = true, limiterTerminates = true)
    }

    @Test
    fun `requests through endpoints are not blocked if config var disabled`() {
        configVars.overrideConfigValue(BackendConfigKey.CONCURRENCY_LIMIT_FILTERS_ENDPOINT_TRACKING_ENABLED, "false")
        testLimiter(limiterEnabled = false, limiterTerminates = false)
    }

    private fun testLimiter(limiterEnabled: Boolean, limiterTerminates: Boolean) {
        var expectedRequestsAllowed = 0
        var expectedRequestsTerminated = 0

        // Add endpoints to access to a list, and track expected counts
        val endpointList = mutableListOf<String>()
        endpointList.add(ENDPOINT1_PATH)
        ++expectedRequestsAllowed

        for (endpointRequestNum in 1..2) {
            endpointList.add(ENDPOINT2_PATH)
            ++expectedRequestsAllowed
        }

        for (endpointRequestNum in 1..(ENDPOINT_CONCURRENCY_LIMIT + 1)) {
            endpointList.add(ENDPOINT3_PATH)
            if (endpointRequestNum > ENDPOINT_CONCURRENCY_LIMIT) {
                ++expectedRequestsTerminated
            } else {
                ++expectedRequestsAllowed
            }
        }

        val totalNumRequests = expectedRequestsAllowed + expectedRequestsTerminated
        requestEntryBlockingInterceptor.setNumRequestsToWaitFor(expectedRequestsAllowed)
        requestExitBlockingInterceptor.setNumRequestsToWaitFor(expectedRequestsTerminated)

        // Execute requests in threads to access endpoints from list
        val terminationStatusCount = AtomicInteger(0)
        val badResponseCount = AtomicInteger(0)
        val threadList = mutableListOf<Thread>()
        for (i in 0 until totalNumRequests) {
            threadList.add(
                thread(start = true, isDaemon = true) {
                    val response = endpointInvoker.invoke(endpointList[i])
                    val statusCode = response.code
                    val responseBody = response.body

                    if (statusCode == LoadSheddingException.STATUS_CODE) {
                        terminationStatusCount.incrementAndGet()
                    } else if (
                        statusCode != HttpStatus.OK_200 ||
                        responseBody == null ||
                        String(responseBody.bytes(), Charsets.UTF_8) != OK_RESPONSE
                    ) {
                        badResponseCount.incrementAndGet()
                    }
                },
            )
        }

        requestEntryBlockingInterceptor.waitForRequests()
        requestExitBlockingInterceptor.waitForRequests()
        requestEntryBlockingInterceptor.releaseRequests()

        threadList.map { it.join(5000) }
        assertThat(badResponseCount.get()).isEqualTo(0)

        // Validate that the metric counting terminated requests matches expectations.
        // We need to get metrics for each label separately due to the (incorrect?) implementation of FakeMetricsClient.
        val expectedTerminationMetricCount = if (limiterEnabled && limiterTerminates) expectedRequestsTerminated else 0
        val requestsTerminatedMetric1 = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
            listOf(
                UnsafeMetricLabel(
                    OperationConcurrencyLimiter.TAG_RESOURCE_NAME,
                    ENDPOINT1_PATH.toDatadogCompatiblePath("GET"),
                ),
            ),
        )

        val requestsTerminatedMetric2 = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
            listOf(
                UnsafeMetricLabel(
                    OperationConcurrencyLimiter.TAG_RESOURCE_NAME,
                    ENDPOINT2_PATH.toDatadogCompatiblePath("GET"),
                ),
            ),
        )

        val requestsTerminatedMetric3 = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
            listOf(
                UnsafeMetricLabel(
                    OperationConcurrencyLimiter.TAG_RESOURCE_NAME,
                    ENDPOINT3_PATH.toDatadogCompatiblePath("GET"),
                ),
            ),
        )

        val totalRequestsTerminated =
            (requestsTerminatedMetric1?.metric?.value?.toInt() ?: 0) +
                (requestsTerminatedMetric2?.metric?.value?.toInt() ?: 0) +
                (requestsTerminatedMetric3?.metric?.value?.toInt() ?: 0)

        assertThat(totalRequestsTerminated).isEqualTo(expectedTerminationMetricCount)

        if (limiterTerminates) {
            assertThat(terminationStatusCount.get()).isEqualTo(expectedTerminationMetricCount)
        } else if (limiterEnabled) {
            // Validate that warnings were logged for requests that would have been terminated
            val numTerminationWarnings = TestWarningAppender.takeEntries().count {
                it.metadata.containsKey(OperationConcurrencyLimiter.TAG_RESOURCE_NAME)
            }
            assertThat(numTerminationWarnings).isEqualTo(expectedRequestsTerminated)
        }
    }

    @Test
    fun `concurrent requests not terminated if through unbound endpoint`() {
        val numRequests = 5 + ENDPOINT_CONCURRENCY_LIMIT // Arbitrary number above limit
        requestEntryBlockingInterceptor.setNumRequestsToWaitFor(0)
        requestExitBlockingInterceptor.setNumRequestsToWaitFor(numRequests)

        // Execute all requests concurrently
        repeat(numRequests) {
            thread(start = true, isDaemon = true) {
                assertThat(endpointInvoker.invoke("/unknown_endpoint").code).isEqualTo(HttpStatus.NOT_FOUND_404)
            }
        }
        requestExitBlockingInterceptor.waitForRequests()

        // Validate that no requests were terminated
        val requestsTerminatedMetric = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
        )
        assertThat(requestsTerminatedMetric?.metric?.value?.toInt() ?: 0).isEqualTo(0)
    }

    @Test
    fun `requests not terminated for sequential access`() {
        val numRequests = 5 + ENDPOINT_CONCURRENCY_LIMIT // Arbitrary number above limit

        // Each access is routed to the same endpoint.
        // Concurrent access should result in terminated requests, but sequential access should let them all through.
        requestEntryBlockingInterceptor.setNumRequestsToWaitFor(0)
        repeat(numRequests) {
            requestExitBlockingInterceptor.setNumRequestsToWaitFor(1)
            assertThat(endpointInvoker.invoke(ENDPOINT1_PATH).code).isEqualTo(HttpStatus.OK_200)
            requestExitBlockingInterceptor.waitForRequests()
        }

        val requestsTerminatedMetric = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
        )
        assertThat(requestsTerminatedMetric?.metric?.value?.toInt() ?: 0).isEqualTo(0)
    }

    @Test
    fun `terminated requests do not reduce concurrency counts`() {
        val numRequestsOverLimit = 5 // Arbitrary number
        val numRequests = ENDPOINT_CONCURRENCY_LIMIT + numRequestsOverLimit
        val numExtraRequests = 2 // Arbitrary number

        requestEntryBlockingInterceptor.setNumRequestsToWaitFor(ENDPOINT_CONCURRENCY_LIMIT)
        requestExitBlockingInterceptor.setNumRequestsToWaitFor(numRequestsOverLimit)

        // Each access uses same endpoint.
        // Concurrent access should result in some requests being terminated.
        // Execute all requests concurrently.
        // Wait for terminated requests to return. Allowed requests should continue waiting as if they are still running.
        val terminationCounter = AtomicInteger(0)
        val badResponseCount = AtomicInteger(0)
        val threadFunc: () -> Unit = {
            val statusCode = endpointInvoker.invoke(API_PATH).code
            if (statusCode == LoadSheddingException.STATUS_CODE) {
                terminationCounter.incrementAndGet()
            } else if (statusCode != HttpStatus.OK_200) {
                badResponseCount.incrementAndGet()
            }
        }
        val threadList = mutableListOf<Thread>()
        repeat(numRequests) {
            threadList.add(thread(start = true, isDaemon = true, block = threadFunc))
        }
        requestEntryBlockingInterceptor.waitForRequests()
        requestExitBlockingInterceptor.waitForRequests()

        // Execute extra requests expecting that they will be terminated.
        // If counts were incorrectly reduced by previously terminated requests,
        // then some of the extra requests will not be terminated.
        requestExitBlockingInterceptor.setNumRequestsToWaitFor(numExtraRequests)
        repeat(numExtraRequests) {
            threadList.add(thread(start = true, isDaemon = true, block = threadFunc))
        }
        requestExitBlockingInterceptor.waitForRequests()
        requestEntryBlockingInterceptor.releaseRequests()
        completionBlockingInterceptor.waitForCompletion()

        // Validate the expected number of terminated requests.
        val requestsTerminatedMetric = metricsClient.getLastMetricByTypeAndIdentifier(
            TypedMetric.MetricType.COUNTER,
            OperationConcurrencyLimiter.METRIC_CONCURRENT_URL_BLOCKED,
        )
        val numExpectedTerminations = numRequestsOverLimit + numExtraRequests
        assertThat(requestsTerminatedMetric?.metric?.value?.toInt() ?: 0).isEqualTo(numExpectedTerminations)

        threadList.map { it.join(5000) }
        assertThat(terminationCounter.get()).isEqualTo(numExpectedTerminations)
        assertThat(badResponseCount.get()).isEqualTo(0)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            val webConfig = TESTING_WEB_CONFIG.copy(
                jetty_min_thread_pool_size = 32,
                jetty_max_thread_pool_size = 200,
            )
            install(TestMiskCoreModule(webConfig = webConfig))

            multibind<NetworkInterceptor.Factory>().to<CompletionBlockingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestExitBlockingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<UrlConcurrencyLimitInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestEntryBlockingInterceptor.Factory>()

            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            install(WebActionModule.create<TestRestAction>())
            install(FaireExecutorsModule())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(API_PATH)
            @Unauthenticated
            fun get(): String = OK_RESPONSE

            @Get(ENDPOINT1_PATH)
            @Unauthenticated
            fun get1(): String = OK_RESPONSE

            @Get(ENDPOINT2_PATH)
            @Unauthenticated
            fun get2(): String = OK_RESPONSE

            @Get(ENDPOINT3_PATH)
            @Unauthenticated
            fun get3(): String = OK_RESPONSE
        }
    }

    class RequestEntryBlockingInterceptor : NetworkInterceptor {
        private val conditionLock = ReentrantLock()
        private val releaseConditionVar = conditionLock.newCondition()
        private val waitConditionVar = conditionLock.newCondition()
        private var numToWaitFor = 0
        private var requestCount = 0

        override fun intercept(chain: NetworkChain) {
            conditionLock.withLock {
                ++requestCount

                if (requestCount == numToWaitFor) {
                    waitConditionVar.signalAll()
                }

                if (requestCount <= numToWaitFor) {
                    if (!releaseConditionVar.await(5, TimeUnit.SECONDS)) {
                        throw TimeoutException()
                    }
                }

                return chain.proceed(chain.httpCall)
            }
        }

        fun setNumRequestsToWaitFor(num: Int) {
            numToWaitFor = num
            requestCount = 0
        }

        fun waitForRequests() {
            conditionLock.withLock {
                if (requestCount < numToWaitFor) {
                    if (!waitConditionVar.await(5, TimeUnit.SECONDS)) {
                        throw TimeoutException()
                    }
                }
            }
        }

        fun releaseRequests() {
            conditionLock.withLock {
                releaseConditionVar.signalAll()
            }
        }

        @Singleton
        class Factory @Inject constructor() : NetworkInterceptor.Factory {
            override fun create(action: Action): NetworkInterceptor = requestEntryBlockingInterceptor
        }
    }

    class RequestExitBlockingInterceptor : NetworkInterceptor {
        private val conditionLock = ReentrantLock()
        private val waitConditionVar = conditionLock.newCondition()
        private var numToWaitFor = 0
        private var exitCount = 0

        override fun intercept(chain: NetworkChain) {
            try {
                return chain.proceed(chain.httpCall)
            } finally {
                conditionLock.withLock {
                    ++exitCount
                    if (exitCount == numToWaitFor) {
                        waitConditionVar.signalAll()
                    }
                }
            }
        }

        fun setNumRequestsToWaitFor(num: Int) {
            numToWaitFor = num
            exitCount = 0
        }

        fun waitForRequests() {
            conditionLock.withLock {
                if (exitCount < numToWaitFor) {
                    if (!waitConditionVar.await(5, TimeUnit.SECONDS)) {
                        throw TimeoutException()
                    }
                }
            }
        }

        @Singleton
        class Factory @Inject constructor() : NetworkInterceptor.Factory {
            override fun create(action: Action): NetworkInterceptor = requestExitBlockingInterceptor
        }
    }

    class CompletionBlockingInterceptor : NetworkInterceptor {
        private val semaphore: Semaphore = Semaphore(1)
        private val requestCounter = AtomicInteger(0)

        override fun intercept(chain: NetworkChain) {
            semaphore.tryAcquire(0, TimeUnit.SECONDS)
            requestCounter.incrementAndGet()

            try {
                return chain.proceed(chain.httpCall)
            } finally {
                if (requestCounter.decrementAndGet() == 0) {
                    semaphore.release()
                }
            }
        }

        fun waitForCompletion() {
            if (semaphore.tryAcquire(5, TimeUnit.SECONDS)) {
                semaphore.release()
            } else {
                throw TimeoutException()
            }
        }

        @Singleton
        class Factory @Inject constructor() : NetworkInterceptor.Factory {
            override fun create(action: Action): NetworkInterceptor = completionBlockingInterceptor
        }
    }
}

private val requestEntryBlockingInterceptor = RequestEntryBlockingInterceptor()
private val requestExitBlockingInterceptor = RequestExitBlockingInterceptor()
private val completionBlockingInterceptor = CompletionBlockingInterceptor()

private const val ENDPOINT_CONCURRENCY_LIMIT = 2

private const val API_PATH = "/api"
private const val ENDPOINT1_PATH = "/endpoint1"
private const val ENDPOINT2_PATH = "/endpoint2"
private const val ENDPOINT3_PATH = "/endpoint3"

private const val OK_RESPONSE = "OK"
