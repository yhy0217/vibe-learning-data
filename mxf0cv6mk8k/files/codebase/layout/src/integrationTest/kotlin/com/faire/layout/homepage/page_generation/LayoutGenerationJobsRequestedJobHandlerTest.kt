package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.generation.CategoryPageLayoutCalculatorRefreshJob
import com.faire.layout.generation.HomepageLayoutCalculatorRefreshJob
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutGenerationJobsRequestedJobHandlerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var handler: LayoutGenerationJobsRequestedJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `publishes homepage and category page refresh jobs with locale key`() {
        val job = LayoutGenerationJobsRequestedJob(
            retailerToken = retailerToken,
            localeKey = LocaleKey.GERMAN.toLocaleId(),
        )

        handler.handle(job)

        val homepageJobs = jobPublisher.publishedJobs<HomepageLayoutCalculatorRefreshJob>()
        val categoryJobs = jobPublisher.publishedJobs<CategoryPageLayoutCalculatorRefreshJob>()
        assertThat(homepageJobs).isNotEmpty()
        assertThat(categoryJobs).hasSize(1)
        assertThat(homepageJobs.first().identifier).isEqualTo(retailerToken.id)
        assertThat(homepageJobs.first().localeKey).isEqualTo(LocaleKey.GERMAN)
        assertThat(categoryJobs.single().localeKey).isEqualTo(LocaleKey.GERMAN)
    }
}
