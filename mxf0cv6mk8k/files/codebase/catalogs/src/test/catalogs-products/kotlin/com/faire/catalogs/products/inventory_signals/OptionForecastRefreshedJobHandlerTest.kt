package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.products.inventory_signals.metrics.OptionForecastRefreshedParseMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionForecastRefreshedParseMetric.Labels
import com.faire.catalogs.products.inventory_signals.metrics.OptionForecastRefreshedParseMetric.Outcome
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastRefreshedJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.jobqueue.NoopJobPublisher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val UNPARSEABLE_OPTION_TOKEN = "not-a-product-option-token"

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.INVENTORY)
internal class OptionForecastRefreshedJobHandlerTest {
    private val settings: Settings = mockk()
    private val jobPublisher = NoopJobPublisher()
    private val handler = OptionForecastRefreshedJobHandler(
        settings = settings,
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns true
    }

    @Test
    fun `publishes one MaybeRecomputeOptionInventorySignalsJob carrying the full token batch`() {
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        val result = handler.handle(
            OptionForecastRefreshedJob(
                productOptionTokens = listOf(firstOptionToken.id, secondOptionToken.id),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(
                MaybeRecomputeOptionInventorySignalsJob(
                    productOptionTokens = setOf(firstOptionToken, secondOptionToken),
                ),
            )
        assertOutcomeCount(Outcome.PARSED, 1)
        assertRequestCount(2)
    }

    @Test
    fun `killswitch off acknowledges the message and does not publish a recompute`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns false
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val result = handler.handle(
            OptionForecastRefreshedJob(productOptionTokens = listOf(optionToken.id)),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        // Counted anyway, so drift stays visible across the shadow period the killswitch is off for.
        assertOutcomeCount(Outcome.PARSED, 1)
        assertNoRequestRecorded()
    }

    @Test
    fun `unparseable token is dropped and the rest of the batch is published`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val result = handler.handle(
            OptionForecastRefreshedJob(
                productOptionTokens = listOf(UNPARSEABLE_OPTION_TOKEN, optionToken.id),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(
                MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken)),
            )
        assertOutcomeCount(Outcome.PARTIALLY_PARSED, 1)
        assertRequestCount(1)
    }

    @Test
    fun `null token in the batch is dropped and the rest is published`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val result = handler.handle(
            OptionForecastRefreshedJob(
                productOptionTokens = listOf(null, optionToken.id),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(
                MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken)),
            )
        assertOutcomeCount(Outcome.PARTIALLY_PARSED, 1)
        assertRequestCount(1)
    }

    @Test
    fun `a token the DAG repeated in the batch still counts as fully parsed`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        handler.handle(
            OptionForecastRefreshedJob(productOptionTokens = listOf(optionToken.id, optionToken.id)),
        )

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(
                MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken)),
            )
        assertOutcomeCount(Outcome.PARSED, 1)
        assertRequestCount(1)
    }

    @Test
    fun `a batch of only unparseable tokens acknowledges the message without publishing`() {
        val result = handler.handle(
            OptionForecastRefreshedJob(productOptionTokens = listOf(UNPARSEABLE_OPTION_TOKEN)),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertOutcomeCount(Outcome.UNPARSEABLE, 1)
        assertNoRequestRecorded()
    }

    @Test
    fun `a body missing product_option_tokens is acknowledged rather than retried until dead-lettered`() {
        val result = handler.handle(OptionForecastRefreshedJob(productOptionTokens = null))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertOutcomeCount(Outcome.MISSING_TOKEN_LIST, 1)
        assertNoRequestRecorded()
    }

    @Test
    fun `an empty batch is counted apart from a body that dropped the field`() {
        val result = handler.handle(OptionForecastRefreshedJob(productOptionTokens = listOf()))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertOutcomeCount(Outcome.EMPTY_BATCH, 1)
        assertNoRequestRecorded()
    }

    private fun assertOutcomeCount(outcome: Outcome, count: Int) {
        assertThatMetric(OptionForecastRefreshedParseMetric)
            .withLabels(Labels.OUTCOME withValue outcome)
            .hasCountOf(count)
            .recordedNoOtherMetrics()
    }

    private fun assertRequestCount(optionCount: Int) {
        assertThatMetric(OptionInventorySignalRecomputeRequestMetric)
            .withLabels(OptionInventorySignalRecomputeRequestMetric.Labels.SOURCE withValue Source.FORECAST_REFRESH)
            .hasCountOf(optionCount)
            .recordedNoOtherMetrics()
    }

    private fun assertNoRequestRecorded() {
        assertThatMetric(OptionInventorySignalRecomputeRequestMetric)
            .withLabels(OptionInventorySignalRecomputeRequestMetric.Labels.SOURCE withValue Source.FORECAST_REFRESH)
            .recordedNoMetrics()
    }
}
