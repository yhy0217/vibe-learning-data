package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.generation.CategoryPageLayoutCalculatorRefreshJob
import com.faire.layout.generation.HomepageLayoutCalculatorRefreshJob
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Verifies that [RetailerLayoutCalculatorService.publishLayoutGenerationJobs] in the layout service
 * can successfully publish its mirrored refresh jobs. Both [HomepageLayoutCalculatorRefreshJob]
 * and [CategoryPageLayoutCalculatorRefreshJob] queues must be registered in `LayoutTasksModule`
 * for this to work — this test guards against forgetting to register a queue.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RetailerLayoutCalculatorServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerLayoutCalculatorService: RetailerLayoutCalculatorService

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `publishLayoutGenerationJobs publishes homepage and category refresh jobs`() {
        val retailerToken = Token.generate<RETAILER>()

        retailerLayoutCalculatorService.publishLayoutGenerationJobs(
            retailerToken = retailerToken,
            localeKey = LocaleKey.GERMAN,
        )

        val homepageJobs = jobPublisher.publishedJobs<HomepageLayoutCalculatorRefreshJob>()
        val categoryJobs = jobPublisher.publishedJobs<CategoryPageLayoutCalculatorRefreshJob>()
        assertThat(homepageJobs).isNotEmpty()
        assertThat(categoryJobs).hasSize(1)
        assertThat(homepageJobs.first().identifier).isEqualTo(retailerToken.id)
        assertThat(homepageJobs.first().localeKey).isEqualTo(LocaleKey.GERMAN)
        assertThat(categoryJobs.single().identifier).isEqualTo(retailerToken.id)
        assertThat(categoryJobs.single().localeKey).isEqualTo(LocaleKey.GERMAN)
    }
}
