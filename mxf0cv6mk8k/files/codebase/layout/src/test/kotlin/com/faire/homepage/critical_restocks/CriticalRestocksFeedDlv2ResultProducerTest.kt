package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric.Outcome
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksFeedDlv2ResultProducerTest {
    private val producer = CriticalRestocksFeedDlv2ResultProducer()

    @Test
    fun `found scores are used and counted as a hit`() {
        val scores = CriticalRestocksTestData.products(3).associateWith { 0.5 }

        val result = producer.produces(Result.success(CriticalRestocksCachedDlv2Scores.Found(scores)))

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.Cached(scores))
        assertThatMetric(CriticalRestocksFeedScoresCacheMetric)
            .withLabels(OUTCOME withValue Outcome.HIT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `missing scores fall back to the due order and count as a miss`() {
        val result = producer.produces(Result.success(CriticalRestocksCachedDlv2Scores.Missing))

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.CacheMiss)
        assertThatMetric(CriticalRestocksFeedScoresCacheMetric)
            .withLabels(OUTCOME withValue Outcome.MISS)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `scores that were not looked up fall back to the due order without counting`() {
        val result = producer.produces(Result.success(CriticalRestocksCachedDlv2Scores.NotLookedUp))

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.CacheMiss)
        assertThatMetric(CriticalRestocksFeedScoresCacheMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a timed-out lookup falls back to the due order and counts a timeout`() {
        val result = producer.produces(Result.failure(RuntimeTimeoutException("redis")))

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.CacheMiss)
        assertThatMetric(CriticalRestocksFeedScoresCacheMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed lookup falls back to the due order and counts an error`() {
        val result = producer.produces(Result.failure(IllegalStateException("redis")))

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.CacheMiss)
        assertThatMetric(CriticalRestocksFeedScoresCacheMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }
}
