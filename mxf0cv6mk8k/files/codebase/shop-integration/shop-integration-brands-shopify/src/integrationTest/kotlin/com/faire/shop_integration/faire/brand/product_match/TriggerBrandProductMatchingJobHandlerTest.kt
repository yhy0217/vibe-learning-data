package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.BRAND_SKU_MATCHING_DEBOUNCE_PERIOD_MINUTES
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class TriggerBrandProductMatchingJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: TriggerBrandProductMatchingJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(BRAND_SKU_MATCHING_DEBOUNCE_PERIOD_MINUTES, 10L)
        jobPublisher.clearJobs<RunBrandProductMatchingJob>()
    }

    @Test
    fun `first trigger for a brand is published immediately as RunBrandProductMatchingJob`() {
        handler.handle(TriggerBrandProductMatchingJob(brandToken))

        val immediate = jobPublisher.takePublishedJobs<RunBrandProductMatchingJob>()
        assertThat(immediate).hasSize(1)
        assertThat(immediate.single().brandToken).isEqualTo(brandToken)
        assertThat(jobPublisher.delayedJobsInQueueCount<RunBrandProductMatchingJob>()).isEqualTo(0)
    }

    @Test
    fun `second trigger within window is delay-published`() {
        handler.handle(TriggerBrandProductMatchingJob(brandToken))
        jobPublisher.clearJobs<RunBrandProductMatchingJob>()

        handler.handle(TriggerBrandProductMatchingJob(brandToken))

        assertThat(jobPublisher.takePublishedJobs<RunBrandProductMatchingJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<RunBrandProductMatchingJob>()).isEqualTo(1)
        val delayed = jobPublisher.getDelayedJobsByType<RunBrandProductMatchingJob>()
        assertThat(delayed.single().job.brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `third trigger within window is dropped`() {
        handler.handle(TriggerBrandProductMatchingJob(brandToken)) // immediate
        handler.handle(TriggerBrandProductMatchingJob(brandToken)) // scheduled
        handler.handle(TriggerBrandProductMatchingJob(brandToken)) // dropped

        // Only the first arrival was published immediately.
        assertThat(jobPublisher.takePublishedJobs<RunBrandProductMatchingJob>()).hasSize(1)
        // Only the second arrival was delay-queued; the third was dropped (no double-queue).
        assertThat(jobPublisher.delayedJobsInQueueCount<RunBrandProductMatchingJob>()).isEqualTo(1)
    }

    @Test
    fun `different brands do not collide`() {
        val otherBrand = Token.generate<BRAND>()

        handler.handle(TriggerBrandProductMatchingJob(brandToken))
        handler.handle(TriggerBrandProductMatchingJob(otherBrand))

        val immediate = jobPublisher.takePublishedJobs<RunBrandProductMatchingJob>()
        assertThat(immediate.map { it.brandToken })
            .containsExactlyInAnyOrder(brandToken, otherBrand)
        assertThat(jobPublisher.delayedJobsInQueueCount<RunBrandProductMatchingJob>()).isEqualTo(0)
    }
}
