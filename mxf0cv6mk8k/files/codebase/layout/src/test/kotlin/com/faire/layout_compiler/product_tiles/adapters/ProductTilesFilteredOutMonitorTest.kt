package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.Clock
import com.faire.layout.LayoutConfigKey
import com.faire.layout_compiler.ComponentDisplayPage
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val THRESHOLD = 10.0

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductTilesFilteredOutMonitorTest {
    private val configVars = mockk<ConfigVars>()
    private val monitor = ProductTilesFilteredOutMonitor(configVars)

    @BeforeEach
    fun setUp() {
        Logger.setInstances(FakeEnv(Env.TEST), Clock(), null, setOf(TestWarningAppender.getFactory()), null)
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
    }

    @Test
    fun `records product tile enrichment into the shared metric and tags the warning with the source`() {
        every { configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT) } returns THRESHOLD

        monitor.record(
            originalCount = 4,
            filteredCount = 2,
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
            source = ProductTilesFilteredOutSource.PRODUCT_TILE_ENRICHMENT,
        )

        assertThatMetric(LayoutProductTilesWithBrandsProducerMetric)
            .withLabels(LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.CATEGORY_PAGE)
            .hasSumValueOf(50.0)

        val warningLog = TestWarningAppender.takeLastEntry()!!
        assertThat(warningLog.message).isEqualTo("Too many products were filtered out")
        assertThat(warningLog.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "threshold" to THRESHOLD,
                "source" to ProductTilesFilteredOutSource.PRODUCT_TILE_ENRICHMENT.name,
            ),
        )
    }
}
