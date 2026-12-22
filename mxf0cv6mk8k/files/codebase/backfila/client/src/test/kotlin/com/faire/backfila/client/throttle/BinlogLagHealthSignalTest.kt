package com.faire.backfila.client.throttle

import com.faire.backfila.BackfilaSetting
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.retrofit.FakeCall.Companion.mockError
import com.faire.retrofit.FakeCall.Companion.mockSuccess
import com.faire.settings.FakeSettings
import com.faire.vendor.datadog.DatadogApi
import com.faire.vendor.datadog.DatadogMetricsResponse
import com.faire.vendor.datadog.DatadogSeries
import com.faire.vendor.datadog.FakeDatadogApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import retrofit2.Call
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BACKFILA)
internal class BinlogLagHealthSignalTest {
    @Test
    fun `lag maps to health at each threshold`() {
        assertThat(healthForLagSeconds(TimeUnit.MINUTES.toSeconds(2) - 1.0)).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(healthForLagSeconds(TimeUnit.MINUTES.toSeconds(2).toDouble())).isEqualTo(DatabaseHealth.DEGRADED)
        assertThat(healthForLagSeconds(TimeUnit.MINUTES.toSeconds(5) - 1.0)).isEqualTo(DatabaseHealth.DEGRADED)
        assertThat(healthForLagSeconds(TimeUnit.MINUTES.toSeconds(5).toDouble())).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `cache hits do not resample Datadog`() {
        val datadog = StubDatadogApi(lagSeconds = TimeUnit.MINUTES.toSeconds(10).toDouble())
        val clock = TestClock()
        val signal = signal(datadog, clock)

        assertThat(signal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)
        datadog.lagSeconds = TimeUnit.MINUTES.toSeconds(1).toDouble()
        assertThat(signal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)
        assertThat(datadog.metricDataCalls).isEqualTo(1)

        clock.advance(Duration.ofSeconds(61))
        assertThat(signal.health()).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(datadog.metricDataCalls).isEqualTo(2)
    }

    @Test
    fun `missing lag samples are unhealthy`() {
        assertThat(signal(StubDatadogApi(lagSeconds = null), TestClock()).health()).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `datadog errors fail open by default`() {
        assertThat(signal(StubDatadogApi(fail = true), TestClock()).health()).isEqualTo(DatabaseHealth.HEALTHY)
    }

    @Test
    fun `datadog errors fail closed when configured`() {
        val settings = FakeSettings.create(definitions = setOf(BackfilaSetting))
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_DD_FAIL_OPEN, false)
        val signal = BinlogLagHealthSignal(
            datadogApi = StubDatadogApi(fail = true),
            settings = settings,
            clock = TestClock(),
            store = FakeThrottleStateStore(),
        )
        assertThat(signal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `trailing null point uses the last finite lag`() {
        val datadog = StubDatadogApi(
            points = listOf(
                listOf(1_000.0, TimeUnit.MINUTES.toSeconds(1).toDouble()),
                listOf(2_000.0, null),
            ),
        )
        assertThat(signal(datadog, TestClock()).health()).isEqualTo(DatabaseHealth.HEALTHY)
    }

    @Test
    fun `NaN lag is treated as missing`() {
        assertThat(healthForLagSeconds(Double.NaN)).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `negative lag is treated as missing`() {
        assertThat(healthForLagSeconds(-1.0)).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `lag thresholds come from settings`() {
        val settings = FakeSettings.create(definitions = setOf(BackfilaSetting))
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_DEGRADED_LAG_SECONDS, 10L)
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_UNHEALTHY_LAG_SECONDS, 20L)
        val healthFor = { lagSeconds: Double ->
            BinlogLagHealthSignal(
                datadogApi = StubDatadogApi(lagSeconds = lagSeconds),
                settings = settings,
                clock = TestClock(),
                store = FakeThrottleStateStore(),
            ).health()
        }

        assertThat(healthFor(9.0)).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(healthFor(10.0)).isEqualTo(DatabaseHealth.DEGRADED)
        assertThat(healthFor(20.0)).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    @Test
    fun `queries the max binlog lag of the configured replica over the last five minutes`() {
        val datadog = StubDatadogApi(lagSeconds = 1.0)
        val clock = TestClock()
        val settings = FakeSettings.create(definitions = setOf(BackfilaSetting))
        settings.writeSingleValue(BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER, "test-replica")

        BinlogLagHealthSignal(
            datadogApi = datadog,
            settings = settings,
            clock = clock,
            store = FakeThrottleStateStore(),
        ).health()

        val now = clock.currentTimeSeconds()
        assertThat(datadog.lastRequest).isEqualTo(
            Triple(
                now - TimeUnit.MINUTES.toSeconds(5),
                now,
                "max:aws.rds.aurora_binlog_replica_lag{dbinstanceidentifier:test-replica}",
            ),
        )
    }

    @Test
    fun `callers get the expired sample while another caller refreshes it`() {
        val datadog = StubDatadogApi(lagSeconds = TimeUnit.MINUTES.toSeconds(10).toDouble())
        val clock = TestClock()
        val signal = signal(datadog, clock)
        assertThat(signal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)

        clock.advance(Duration.ofSeconds(61))
        datadog.lagSeconds = TimeUnit.MINUTES.toSeconds(1).toDouble()
        val refreshing = CountDownLatch(1)
        val release = CountDownLatch(1)
        datadog.onMetricData = {
            refreshing.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        val refresher = CompletableFuture.supplyAsync { signal.health() }
        assertThat(refreshing.await(10, TimeUnit.SECONDS)).isTrue()

        assertThat(signal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)
        release.countDown()
        assertThat(refresher.get(10, TimeUnit.SECONDS)).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(signal.health()).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(datadog.metricDataCalls).isEqualTo(2)
    }

    @Test
    fun `a sample shared by another pod skips Datadog until it goes stale`() {
        val clock = TestClock()
        val store = FakeThrottleStateStore()
        val sampler = StubDatadogApi(lagSeconds = TimeUnit.MINUTES.toSeconds(10).toDouble())
        val follower = StubDatadogApi(lagSeconds = TimeUnit.MINUTES.toSeconds(1).toDouble())

        assertThat(signal(sampler, clock, store).health()).isEqualTo(DatabaseHealth.UNHEALTHY)
        clock.advance(Duration.ofSeconds(30))
        val followerSignal = signal(follower, clock, store)
        assertThat(followerSignal.health()).isEqualTo(DatabaseHealth.UNHEALTHY)
        assertThat(follower.metricDataCalls).isEqualTo(0)

        clock.advance(Duration.ofSeconds(30))
        assertThat(followerSignal.health()).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(follower.metricDataCalls).isEqualTo(1)
        assertThat(store.health.values.single().health).isEqualTo(DatabaseHealth.HEALTHY)
    }

    @Test
    fun `a local cache hit does not read the shared sample`() {
        val clock = TestClock()
        val store = FakeThrottleStateStore()
        val signal = signal(StubDatadogApi(lagSeconds = 1.0), clock, store)

        signal.health()
        signal.health()
        assertThat(store.healthReads).isEqualTo(1)
    }

    @Test
    fun `an unavailable store falls back to Datadog`() {
        val datadog = StubDatadogApi(lagSeconds = TimeUnit.MINUTES.toSeconds(3).toDouble())
        val store = FakeThrottleStateStore().apply { unavailable = true }

        assertThat(signal(datadog, TestClock(), store).health()).isEqualTo(DatabaseHealth.DEGRADED)
        assertThat(datadog.metricDataCalls).isEqualTo(1)
    }

    @Test
    fun `a health derived from a Datadog error is not shared`() {
        val store = FakeThrottleStateStore()

        assertThat(signal(StubDatadogApi(fail = true), TestClock(), store).health()).isEqualTo(DatabaseHealth.HEALTHY)
        assertThat(store.health).isEmpty()
    }

    @Test
    fun `a missing lag sample is shared`() {
        val store = FakeThrottleStateStore()

        assertThat(signal(StubDatadogApi(lagSeconds = null), TestClock(), store).health())
            .isEqualTo(DatabaseHealth.UNHEALTHY)
        assertThat(store.health.values.single().health).isEqualTo(DatabaseHealth.UNHEALTHY)
    }

    private fun healthForLagSeconds(lagSeconds: Double): DatabaseHealth =
        signal(StubDatadogApi(lagSeconds = lagSeconds), TestClock()).health()

    private fun signal(
        datadog: DatadogApi,
        clock: TestClock,
        store: ThrottleStateStore = FakeThrottleStateStore(),
    ): BinlogLagHealthSignal {
        return BinlogLagHealthSignal(
            datadogApi = datadog,
            settings = FakeSettings.create(definitions = setOf(BackfilaSetting)),
            clock = clock,
            store = store,
        )
    }

    private class StubDatadogApi(
        var lagSeconds: Double? = null,
        var fail: Boolean = false,
        var points: List<List<Double?>>? = null,
    ) : FakeDatadogApi() {
        var metricDataCalls: Int = 0
            private set
        var lastRequest: Triple<Long, Long, String>? = null
            private set
        var onMetricData: () -> Unit = {}

        override fun metricData(
            fromUnixTime: Long,
            toUnixTime: Long,
            query: String,
        ): Call<DatadogMetricsResponse> {
            metricDataCalls++
            lastRequest = Triple(fromUnixTime, toUnixTime, query)
            onMetricData()
            if (fail) {
                return mockError { "datadog down" }
            }
            val customPoints = points
            val lag = lagSeconds
            val series = when {
                customPoints != null -> listOf(
                    DatadogSeries(tag_set = listOf(), pointlist = customPoints),
                )
                lag == null -> listOf()
                else -> listOf(
                    DatadogSeries(
                        tag_set = listOf(),
                        pointlist = listOf(listOf(toUnixTime.toDouble() * 1000, lag)),
                    ),
                )
            }
            return mockSuccess { DatadogMetricsResponse(status = "ok", series = series) }
        }
    }
}
