package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SelectedProduct
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric.Outcome
import com.faire.layout.UnimplementedLayoutCompilerContext
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val DUE_FINAL = 0.2
private val PRODUCTS = List(3) { Token.generate<PRODUCT>() }
private val SCORES_COMPUTED_AT = DateTime.parse("2026-10-21T00:00:00Z")

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksFeedExclusionsProducerTest {
    private val producer = CriticalRestocksFeedExclusionsProducer()
    private val context = object : UnimplementedLayoutCompilerContext() {
        override val retailerTokenOptional: Token<RETAILER> = Token.generate<RETAILER>()
    }

    @Test
    fun `a treatment selection excludes its products and records filtered`() {
        assertThat(producer.produces(context, Result.success(selected(Arm.TREATMENT))).productTokens)
            .isEqualTo(PRODUCTS.toSet())
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.FILTERED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a control selection excludes nothing and records not_filtered`() {
        assertThat(producer.produces(context, Result.success(selected(Arm.CONTROL))))
            .isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.NOT_FILTERED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a selection below the gate excludes nothing and records not_filtered`() {
        assertThat(producer.produces(context, Result.success(Suppressed(SuppressReason.BELOW_GATE))))
            .isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.NOT_FILTERED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed selection excludes nothing and records an error`() {
        assertThat(producer.produces(context, Result.failure(IllegalStateException("selection"))))
            .isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `an unavailable due score excludes nothing and records an error`() {
        assertThat(producer.produces(context, Result.success(Suppressed(SuppressReason.SCORE_UNAVAILABLE))))
            .isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a timed-out selection excludes nothing and records a timeout`() {
        assertThat(producer.produces(context, Result.failure(RuntimeTimeoutException("selection"))))
            .isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `no selection on a later feed page excludes nothing and records no outcome`() {
        assertThat(producer.produces(context, Result.success(null))).isEqualTo(CriticalRestocksFeedExclusions.NONE)
        assertThatMetric(CriticalRestocksFeedDedupOutcomeMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
    }

    private fun selected(arm: Arm): Selected = Selected(
        arm = arm,
        products = PRODUCTS.map { token ->
            SelectedProduct(productToken = token, brandToken = Token.generate(), dueFinal = DUE_FINAL, pinned = false)
        },
        dueScoresComputedAt = SCORES_COMPUTED_AT,
    )
}
