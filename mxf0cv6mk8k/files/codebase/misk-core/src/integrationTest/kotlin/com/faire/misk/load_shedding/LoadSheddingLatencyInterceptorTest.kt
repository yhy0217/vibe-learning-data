package com.faire.misk.load_shedding

import com.faire.api.ApiException
import com.faire.api.LoadSheddingException
import com.faire.api.common.toApiError
import com.faire.common.Randoms
import com.faire.core.env.BackendConfigKey.LOAD_SHEDDING_LATENCY_CRITICAL_SHEDDABLE
import com.faire.core.env.BackendConfigKey.LOAD_SHEDDING_LATENCY_FILTER_ON
import com.faire.core.env.BackendConfigKey.LOAD_SHEDDING_POD_TESTING_NAME
import com.faire.core.env.BackendConfigKey.LOAD_SHEDDING_WARMUP_DELAY_SECONDS
import com.faire.core.env.BackendConfigKey.LOAD_SHEDDING_WARMUP_MODE
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey.POD_NAME
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.RequestInformation.Companion.PERF_DARK_READ_HEADER
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GrpcTestServiceClient
import com.faire.misk.load_shedding.LoadSheddingApi.Companion.AVAILABLE_WHEN_DEGRADED_PATH
import com.faire.misk.load_shedding.LoadSheddingApi.Companion.CRITICAL_PATH
import com.faire.misk.load_shedding.LoadSheddingApi.Companion.DARK_READS_PATH
import com.faire.misk.load_shedding.LoadSheddingApi.Companion.LOW_PATH
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.priority.Priority
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.webserver.WebServerSetting
import com.faire.webserver.load_shedding.LatencyLoadSheddingBlockedMetric
import com.faire.webserver.load_shedding.LatencyLoadSheddingBlockedMetric.Labels
import com.faire.webserver.load_shedding.LoadSheddingLatencyLimiter
import com.faire.webserver.load_shedding.LoadSheddingLatencyLimiter.Companion.TAG_REQUEST_SHED
import com.faire.webserver.load_shedding.LoadSheddingLatencyTestModule
import com.faire.webserver.load_shedding.PriorityLimiterProvider.Companion.PRIORITY_LIMITER_NAME
import com.faire.webserver.load_shedding.TestPriorityLimiterProvider
import com.faire.webserver.load_shedding.limiter.MicrometerMetricsRegistry
import com.faire.webserver.load_shedding.limiter.MicrometerMetricsRegistry.Companion.METRIC_PREFIX
import com.faire.webserver.load_shedding.limiter.MicrometerMetricsRegistry.Companion.WARMUP_METRIC_PREFIX
import com.faire.webserver.load_shedding.limiter.NetflixConcurrencyLimiting
import com.faire.webserver.load_shedding.limiter.NetflixLimiterConfiguration
import com.faire.webserver.load_shedding.limiter.PriorityConfiguration
import com.netflix.concurrency.limits.Limiter.Listener
import com.netflix.concurrency.limits.MetricIds
import com.netflix.concurrency.limits.limit.Gradient2Limit
import com.netflix.concurrency.limits.limit.WindowedLimit
import com.netflix.concurrency.limits.limit.window.AverageSampleWindowFactory
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.micrometer.core.instrument.MeterRegistry
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.Optional
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.random.Random

private const val ERROR_MESSAGE = "Service is overloaded."

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class LoadSheddingLatencyInterceptorTest {

    @MiskTestModule
    val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var priorityLimiterProvider: TestPriorityLimiterProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var randoms: Randoms

    @Inject
    private lateinit var loadSheddingMetricRegistry: MicrometerMetricsRegistry

    @Inject
    private lateinit var meterRegistry: MeterRegistry

    @BeforeEach
    fun setup() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")
        meterRegistry.clear()
    }

    @Test
    fun `LOAD_SHEDDING_POD_TESTING_NAME can have multiple pod names`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_POD_TESTING_NAME, "pod-a,pod-b")

        configVars.overrideConfigValue(POD_NAME, "pod-a")
        assertThat(LoadSheddingLatencyLimiter.isPodUnderLoadSheddingTesting(configVars)).isTrue()

        configVars.overrideConfigValue(POD_NAME, "pod-b")
        assertThat(LoadSheddingLatencyLimiter.isPodUnderLoadSheddingTesting(configVars)).isTrue()

        // Make sure we don't do a naive string.contains.
        configVars.overrideConfigValue(POD_NAME, "pod")
        assertThat(LoadSheddingLatencyLimiter.isPodUnderLoadSheddingTesting(configVars)).isFalse()
    }

    @Test
    fun `does not reject requests if the load shedding is off`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "false")
        val path = LOW_PATH

        val listeners = tieUpCapacity()
        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$path",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()
        }
        freeThePartitionLimits(listeners)
    }

    @Test
    fun `does not reject requests if endpoint has @AvailableWhenDegraded`() {
        val path = AVAILABLE_WHEN_DEGRADED_PATH

        val listeners = tieUpCapacity()

        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flaky
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$path",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `allows for isolating a single pod for testing load shedding`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "false")
        val path = LOW_PATH

        val listeners = tieUpCapacity()

        // Isolate a specific pod for testing
        configVars.overrideConfigValue(
            LOAD_SHEDDING_POD_TESTING_NAME,
            configVars.getString(POD_NAME),
        )

        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$path",
                    Labels.ENDPOINT_PRIORITY withValue Priority.LOW,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `by default do not allow shedding CRITICAL requests unless the boolean config var is turned on`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")
        val path = CRITICAL_PATH

        val listeners = tieUpCapacity()
        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$path",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()
        }

        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_CRITICAL_SHEDDABLE, "true")
        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$path",
                    Labels.ENDPOINT_PRIORITY withValue Priority.CRITICAL,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `do not allow shedding of dark reads during load test`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")
        val path = DARK_READS_PATH
        val listeners = tieUpCapacity()

        // we shed the request to the dark reads endpoint because we do not provide a dark reads header
        with(endpointInvoker.invoke(path)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)
        }

        // we shed the request to the dark reads endpoint because we do not provide a value to the dark reads header
        with(
            endpointInvoker.invoke(
                path = path,
                headers = httpHeadersOf(PERF_DARK_READ_HEADER to ""),
            ),
        ) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)
        }

        with(
            endpointInvoker.invoke(
                path = path,
                headers = httpHeadersOf(PERF_DARK_READ_HEADER to "true"),
            ),
        ) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `does not shed during the BLIND warmup window, then sheds once it elapses`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")
        configVars.overrideConfigValue(LOAD_SHEDDING_WARMUP_DELAY_SECONDS, "60")
        configVars.overrideConfigValue(LOAD_SHEDDING_WARMUP_MODE, "BLIND_WARMUP")

        val listeners = tieUpCapacity()

        with(endpointInvoker.invoke(LOW_PATH)) {
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$LOW_PATH",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()
        }

        clock.advance(Duration.ofSeconds(61))

        with(endpointInvoker.invoke(LOW_PATH)) {
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$LOW_PATH",
                    Labels.ENDPOINT_PRIORITY withValue Priority.LOW,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `fakes rejections during the SHADOW warmup window, then sheds once it elapses`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")
        configVars.overrideConfigValue(LOAD_SHEDDING_WARMUP_DELAY_SECONDS, "60")
        configVars.overrideConfigValue(LOAD_SHEDDING_WARMUP_MODE, "SHADOW_WARMUP")

        val listeners = tieUpCapacity()

        with(endpointInvoker.invoke(LOW_PATH)) {
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$LOW_PATH",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()

            assertThat(rejectedCallCount(WARMUP_METRIC_PREFIX)).isEqualTo(1.0)
            assertThat(rejectedCallCount(METRIC_PREFIX)).isEqualTo(0.0)
        }

        clock.advance(Duration.ofSeconds(61))

        with(endpointInvoker.invoke(LOW_PATH)) {
            assertThat(body.string()).contains(ERROR_MESSAGE)
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$LOW_PATH",
                    Labels.ENDPOINT_PRIORITY withValue Priority.LOW,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)

            assertThat(rejectedCallCount(WARMUP_METRIC_PREFIX)).isEqualTo(1.0)
            assertThat(rejectedCallCount(METRIC_PREFIX)).isEqualTo(1.0)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `limiter on startup already has initial latency data`() {
        val limiterConfiguration = NetflixLimiterConfiguration(
            rttTolerance = 1.25,
            longRttWindow = 360,
            smoothingFactor = 0.5,
            minLimitPercentage = 0.25,
            queueFunctionName = "SQUARE_ROOT",
            sampleTimeWindow = 100,
            windowSize = 10,
        )

        // Gradient2 Limit takes in latency values in nanos
        val avgBackendWebLatency = Duration.ofMillis(100).toNanos()

        val limiterWithInitialData = NetflixConcurrencyLimiting.concurrencyLimitingAlgorithm(
            maxConcurrency = 48,
            limiterConfiguration = limiterConfiguration,
            registry = loadSheddingMetricRegistry,
            initialLatencyNano = avgBackendWebLatency,
        )
        // Seeing how there's no variability in latency, the limiter value would hover the max size of thread pool
        assertThat(limiterWithInitialData.limit).isEqualTo(48)

        val limiterWithNoInitialData = NetflixConcurrencyLimiting.concurrencyLimitingAlgorithm(
            maxConcurrency = 48,
            limiterConfiguration = limiterConfiguration,
            registry = loadSheddingMetricRegistry,
            initialLatencyNano = null,
        )

        // Since we didn't provide any initial data to the limiter, it's using its initial value: 50% of the thread pool
        assertThat(limiterWithNoInitialData.limit).isEqualTo(24)

        assertThat(limiterWithInitialData.limit).isGreaterThan(limiterWithNoInitialData.limit)
    }

    @Test
    fun `rejects the GRPC request if the limit for request has been exceeded`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")

        val priorityToMetricValLow = Pair(Priority.EXTRA_LOW, 1.0)

        val listeners = tieUpCapacity()

        val client = GrpcTestServiceClient(endpointInvoker.buildGrpcClient())
        val request = GetGrpcTestRequest(123L, "name", true)

        val call = client.GetGrpcTest()

        assertThatThrownBy { call.executeBlocking(request) }
            .isInstanceOfSatisfying(GrpcException::class.java) { e ->
                assertThat(e.grpcStatus.code).isEqualTo(GrpcStatus.UNAVAILABLE.code)
                assertThat(e.toApiError()!!.message).isEqualTo(ERROR_MESSAGE)
            }

        assertThatMetric(LatencyLoadSheddingBlockedMetric)
            .withLabels(
                Labels.RESOURCE_NAME withValue "post_${call.method.path}",
                Labels.ENDPOINT_PRIORITY withValue priorityToMetricValLow.first,
                Labels.IS_CRITICAL_USER_JOURNEY withValue false,
            )
            .hasCountOf(1)

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry(TAG_REQUEST_SHED, "true")

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `rejects the requests if the limit for request has been exceeded`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")

        val lowPath = LOW_PATH
        val priorityToMetricValLow = Pair(Priority.LOW, 1.0)

        val listeners = tieUpCapacity()

        with(endpointInvoker.invoke(lowPath)) {
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)
            // allow for the two default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$lowPath",
                    Labels.ENDPOINT_PRIORITY withValue priorityToMetricValLow.first,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).containsEntry(TAG_REQUEST_SHED, "true")
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `tie up the capacity, load shed incoming requests, then reset and update the limits by updating a config var`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")

        val lowPath = LOW_PATH
        val priorityToMetricValLow = Pair(Priority.LOW, 1.0)

        val listeners = tieUpCapacity()

        with(endpointInvoker.invoke(lowPath)) {
            assertThat(code).isEqualTo(LoadSheddingException.STATUS_CODE)
            // allow for the two default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).contains(ERROR_MESSAGE)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$lowPath",
                    Labels.ENDPOINT_PRIORITY withValue priorityToMetricValLow.first,
                    Labels.IS_CRITICAL_USER_JOURNEY withValue false,
                )
                .hasCountOf(1)

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).containsEntry(TAG_REQUEST_SHED, "true")
        }

        // Updating the threshold values for limiter partitions, this will effectively reset the old values and set new ones
        setEqualPartitioning()
        // Listeners don't get triggered in tests when we use overrideConfigValue, so need to manually invoke it
        priorityLimiterProvider.valueChanged()

        // Check that the request is not being load shed
        with(endpointInvoker.invoke(lowPath)) {
            // allow for a default headers. Not checking date value because it's "now" and that could be flakey
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)
        }

        freeThePartitionLimits(listeners)
    }

    @Test
    fun `tie up the limit for LOW but still allow new LOW request to come in because we didn't hit the overall limit`() {
        val lowPath = LOW_PATH
        val priorityConfiguration = settings.get(WebServerSetting.LOAD_SHEDDING_PRIORITY_CONFIGURATION)
        val priorityToNumTriesLow = convertThresholdsToNumTries(
            priorityConfiguration.lowPriorityPortion,
            10,
        )

        val lowListeners = mutableListOf<Optional<Listener>>()
        val limiter = priorityLimiterProvider.get()

        for (i in 1..priorityToNumTriesLow) {
            lowListeners.add(limiter.acquire(Priority.LOW))
        }

        with(endpointInvoker.invoke(lowPath)) {
            assertThat(headers["Date"]).isNotNull()
            assertThat(body.string()).isEqualTo("Hello, world!")
            assertThat(code).isEqualTo(200)

            assertThatMetric(LatencyLoadSheddingBlockedMetric)
                .withLabels(
                    Labels.RESOURCE_NAME withValue "get_$lowPath",
                    Labels.ENDPOINT_PRIORITY.withAnyValue,
                    Labels.IS_CRITICAL_USER_JOURNEY.withAnyValue,
                )
                .recordedNoMetrics()
        }

        freeThePartitionLimits(lowListeners)
    }

    @Test
    fun `unit testing the behavior of Gradient2Limiter in steady and burst states`() {
        val jettyThreadPoolSize = 48

        val limit = Gradient2Limit.newBuilder()
            .initialLimit(jettyThreadPoolSize)
            .minLimit((jettyThreadPoolSize * 0.25).toInt())
            .longWindow(600)
            .maxConcurrency(jettyThreadPoolSize)
            .queueSize(4)
            .smoothing(1.2)
            .metricRegistry(loadSheddingMetricRegistry)
            .build()

        // Observing how our limit behaves in the "steady-state":
        // Short requests with insignificant time spread
        var steadyStateTimeStart = clock.currentTimeMillis()
        // The initial value is some portion of our Jetty thread pool
        var steadyStateLimit = limit.limit
        // Feeding up our limiter the requests with different latencies and observing how much it changed
        for (i in 0..jettyThreadPoolSize) {
            steadyStateTimeStart += 10
            steadyStateLimit = limit._update(
                // Request start time: setting up a start time of the request making it so they come at different times
                steadyStateTimeStart,
                // RTT: Our lower bound is p50 latency and upper bound is p75 for backend-web
                randoms.nextLongBetween(30, 70),
                i,
                // this parameter doesn't do anything for calculating the limiter
                false,
            )
        }

        val steadyStateLongRTTMean = meterRegistry["$METRIC_PREFIX.${MetricIds.MIN_RTT_NAME}"]
            .summary()
            .mean()

        val steadyStateShortRTTMean = meterRegistry["$METRIC_PREFIX.${MetricIds.WINDOW_MIN_RTT_NAME}"]
            .summary()
            .mean()

        // Observing how our limit behaves when being subjected to the "burst-state":
        // Long requests with significant time spread (70 - 210ms)
        var burstStateTimeStart = clock.currentTimeMillis() + 1000
        var burstStateLimit = limit.limit
        for (i in 0..jettyThreadPoolSize) {
            burstStateTimeStart += 10
            // Update the value of the limiter based on the parameters below
            burstStateLimit = limit._update(
                // Request start time: setting up a start time of the request making it so they come at different times
                burstStateTimeStart,
                // RTT: Our lower bound is p75 latency and upper bound is p90 for backend-web
                randoms.nextLongBetween(70, 210),
                i,
                // this parameter doesn't do anything for calculating the limiter
                false,
            )
        }

        // Asserting that our limit value is smaller during burst-state comparing to the steady-state
        // as our limit algorithm tries to manage long running requests
        assertThat(burstStateLimit).isLessThan(steadyStateLimit)

        val burstStateLongRTTMean = meterRegistry["$METRIC_PREFIX.${MetricIds.MIN_RTT_NAME}"]
            .summary()
            .mean()

        val burstStateShortRTTMean = meterRegistry["$METRIC_PREFIX.${MetricIds.WINDOW_MIN_RTT_NAME}"]
            .summary()
            .mean()

        assertThat(burstStateLongRTTMean).isGreaterThan(steadyStateLongRTTMean)
        assertThat(burstStateShortRTTMean).isGreaterThan(steadyStateShortRTTMean)
    }

    @Test
    fun `unit test to assert on the behavior of the window limit algorithm`() {
        val threadPool = 48
        val initialLimit = (threadPool * 0.75).toInt()

    /*
        WindowedLimit is basically a wrapper on top of the actual concurrency limiting mechanism.
        In this case, the limiting mechanism is gradient2 limiting algorithm.
        For this particular case, we do not care about the values produced by the limiting mechanism, therefore we
        picked a set of parameters that would result in the limit value being updated
     */
        val simpleLimit = Gradient2Limit
            .newBuilder()
            .longWindow(10)
            .initialLimit(initialLimit) // we need to explicitly specify is the initial limit value
            .queueSize(0)
            .smoothing(1.0)
            .build()

        val windowFactory = AverageSampleWindowFactory.create()
        val timeWindowSize = 10 // for simplicity sake, we are taking a single sample
        val minRTTthreshold = 5L // if the rtt is below this value, window limit ignores it
        val minWindowTime = 100L // the width of the time window for which we consider taking samples

        val concurrencyWindowedLimit = WindowedLimit
            .newBuilder()
            .minWindowTime(minWindowTime, TimeUnit.MILLISECONDS)
            .maxWindowTime(minWindowTime, TimeUnit.MILLISECONDS)
            .minRttThreshold(minRTTthreshold, TimeUnit.MILLISECONDS)
            .windowSize(timeWindowSize)
            .sampleWindowFactory(windowFactory)
            .build(simpleLimit)

        val random = Random(10_000)
    /*
        This is the limit value after taking 10 samples of different RTT's within 100ms
    */
        val limitAfterFirstSampling = takeSamplesForWindowedLimit(
            numOfRequests = 10,
            rtt = 20,
            random = random,
            concurrencyWindowedLimit = concurrencyWindowedLimit,
        )

    /*
        Here we load our limit with high RTTs and observe that the limit value has decreased
    */
        val limitAfterSecondSampling = takeSamplesForWindowedLimit(
            numOfRequests = 10,
            rtt = 100,
            random = random,
            concurrencyWindowedLimit = concurrencyWindowedLimit,
        )
        assertThat(limitAfterSecondSampling).isLessThan(limitAfterFirstSampling)

    /*
        Here we load our limit with RTTs that are below the min threshold, because of that it should ignore them and
        keep the old limit value
    */
        val limitAfterBelowMinRTTLoad = takeSamplesForWindowedLimit(
            numOfRequests = 10,
            rtt = 20,
            random = random,
            concurrencyWindowedLimit = concurrencyWindowedLimit,
        )
        assertThat(limitAfterBelowMinRTTLoad).isEqualTo(limitAfterSecondSampling)

    /*
        Here we load our limit with high RTTs, but because we don't we wait the needed window time (so that the limiter
        processes the new limit value), we would still get the value from the previous limit computation
    */
        val limitBeforeTheWindowTimeIsFullyProcessed = takeSamplesForWindowedLimit(
            numOfRequests = 5,
            rtt = 500,
            random = random,
            concurrencyWindowedLimit = concurrencyWindowedLimit,
        )
        assertThat(limitBeforeTheWindowTimeIsFullyProcessed).isEqualTo(limitAfterSecondSampling)
    }

  /*
     This function helps us calculate the new limit value by processing each request in 10ms time.
     This is needed because the windowTime for our algorithm is 100ms, so by taking 10 requests with 10ms for each
     request, the limiter algorithm would be ready to provide the new limit value.
 */
    private fun takeSamplesForWindowedLimit(
        numOfRequests: Int,
        rtt: Long,
        random: Random,
        concurrencyWindowedLimit: WindowedLimit,
    ): Int {
        var currentTime = 0L
        for (i in 0..numOfRequests) {
            val aboveMinRtt = random.nextLong(rtt * 500_000, rtt * 1_000_000)
            concurrencyWindowedLimit.onSample(currentTime, aboveMinRtt, 48, false)
            currentTime += 10_000_000
        }
        val lastRTT = random.nextLong(rtt * 1_000_000, rtt * 2_000_000)
        concurrencyWindowedLimit.onSample(currentTime, lastRTT, 48, false)
        return concurrencyWindowedLimit.limit
    }

    @Test
    fun `test metric registry  - counters`() {
        configVars.overrideConfigValue(LOAD_SHEDDING_LATENCY_FILTER_ON, "true")

        val listeners = tieUpCapacity()
        freeThePartitionLimits(listeners)

        assertThat(
            meterRegistry["$METRIC_PREFIX.${MetricIds.CALL_NAME}"]
                .tag("id", PRIORITY_LIMITER_NAME)
                .tag("status", "success")
                .counter()
                .count(),
        ).isEqualTo(12.0)
    }

    @Test
    fun `test metric registry - gauges`() {
        // Gauges for MetricRegistry rely on the external registry to flush the value of the gauge
        // See the comments in com.netflix.concurrency.limits.MetricRegistry
        val listeners = tieUpCapacity()
        // Since we are using a static limit algorithm, the limit value doesn't change and stays fixed
        assertThat(
            meterRegistry["$METRIC_PREFIX.${MetricIds.LIMIT_NAME}"]
                .gauge()
                .value(),
        ).isEqualTo(10.0)

        val prioritySet = mapOf(
            Priority.EXTRA_LOW to 1.0,
            Priority.LOW to 1.0,
            Priority.NORMAL to 3.0,
            Priority.CRITICAL to 7.0,
        )

        for ((priority, value) in prioritySet) {
            assertThat(
                meterRegistry["$METRIC_PREFIX.${MetricIds.PARTITION_LIMIT_NAME}"]
                    .tag("partition", priority.name)
                    .gauge()
                    .value(),
            ).isEqualTo(value)
        }
        freeThePartitionLimits(listeners)
    }

    @Test
    fun `test metric registry - distributions`() {
        val listeners = tieUpCapacity()
        val priorityConfiguration = settings.get(WebServerSetting.LOAD_SHEDDING_PRIORITY_CONFIGURATION)
        val priorityToNumTries = mapOf(
            Priority.EXTRA_LOW to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.extraLowPriorityPortion,
                totalLimit = 10,
            ),
            Priority.LOW to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.lowPriorityPortion,
                totalLimit = 10,
            ),
            Priority.NORMAL to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.normalPriorityPortion,
                totalLimit = 10,
            ),
            Priority.CRITICAL to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.criticalPriorityPortion,
                totalLimit = 10,
            ),
        )

        for ((priority, busy) in priorityToNumTries) {
            assertThat(
                meterRegistry["$METRIC_PREFIX.${MetricIds.INFLIGHT_NAME}"]
                    .tag("partition", priority.name)
                    .summary()
                    .max(),
            ).isEqualTo(busy.toDouble())
        }

        freeThePartitionLimits(listeners)
    }

    private fun tieUpCapacity(): List<Optional<Listener>> {
        val listeners = mutableListOf<Optional<Listener>>()
        val limiter = priorityLimiterProvider.get()

        val priorityConfiguration = settings.get(WebServerSetting.LOAD_SHEDDING_PRIORITY_CONFIGURATION)
        val priorityToNumTries = mapOf(
            Priority.EXTRA_LOW to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.extraLowPriorityPortion,
                totalLimit = 10,
            ),
            Priority.LOW to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.lowPriorityPortion,
                totalLimit = 10,
            ),
            Priority.NORMAL to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.normalPriorityPortion,
                totalLimit = 10,
            ),
            Priority.CRITICAL to convertThresholdsToNumTries(
                thresholdRatio = priorityConfiguration.criticalPriorityPortion,
                totalLimit = 10,
            ),
        )

        for ((priority, tries) in priorityToNumTries) {
            for (i in 1..tries) {
                listeners.add(limiter.acquire(priority))
            }
        }
        return listeners
    }

    private fun rejectedCallCount(prefix: String): Double =
        meterRegistry.find("$prefix.${MetricIds.CALL_NAME}")
            .tag("id", PRIORITY_LIMITER_NAME)
            .tag("status", "rejected")
            .counter()
            ?.count() ?: 0.0

    private fun convertThresholdsToNumTries(thresholdRatio: Double, totalLimit: Int): Int {
        return (ceil(totalLimit * thresholdRatio)).coerceAtLeast(1.0).toInt()
    }

    private fun freeThePartitionLimits(listeners: List<Optional<Listener>>) {
        for (listener in listeners) {
            listener.get().onSuccess()
        }
    }

    private fun setEqualPartitioning() {
        settingsMutator.writeSingleValue(
            setting = WebServerSetting.LOAD_SHEDDING_PRIORITY_CONFIGURATION,
            value = PriorityConfiguration(
                extraLowPriorityPortion = 0.25,
                lowPriorityPortion = 0.25,
                normalPriorityPortion = 0.25,
                criticalPriorityPortion = 0.25,
            ),
        )
    }

    class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(LoadSheddingLatencyTestModule)

            install(WebActionModule.create<LoadSheddingApi.HttpAction>())
            install(WebActionModule.create<LoadSheddingApi.GrpcAction>())

            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            multibind<NetworkInterceptor.Factory>().to<LoadSheddingLatencyInterceptor.Factory>()
        }
    }
}

private fun MockTracer.getHttpActionSpan(): MockSpan {
    return finishedSpans().single { it.operationName() == "http.action" }
}
