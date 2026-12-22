package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.jobs.MaybeRunBrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants
import com.faire.catalogs.products.inventory_signals.service.MaybeRunBrandInventoryAlertDigestJobHandler
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private object MaybeRunBrandInventoryAlertDigestJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class MaybeRunBrandInventoryAlertDigestJobHandlerTest {

    @MiskTestModule
    private val module = MaybeRunBrandInventoryAlertDigestJobHandlerTestModule

    @Inject
    private lateinit var handler: MaybeRunBrandInventoryAlertDigestJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        jobPublisher.clearDelayedJobQueue()
        jobPublisher.runJobs(shouldRunJobs = false)
    }

    @Test
    fun `getKeys returns the maybe-run job brand token`() {
        val brandToken = Token.generate<BRAND>()
        val job = MaybeRunBrandInventoryAlertDigestJob(brandToken = brandToken)

        assertThat(handler.getKeys(job)).containsExactly(brandToken)
    }

    @Test
    fun `createDebouncedJobs maps each brand key to a digest job`() {
        val brandToken = Token.generate<BRAND>()
        val job = MaybeRunBrandInventoryAlertDigestJob(brandToken = brandToken)

        assertThat(handler.createDebouncedJobs(setOf(brandToken), job))
            .containsExactly(BrandInventoryAlertDigestJob(brandToken = brandToken))
    }

    @Test
    fun `maybe-run publishes a digest job for a fresh brand`() {
        val brandToken = Token.generate<BRAND>()

        runMaybeRun(MaybeRunBrandInventoryAlertDigestJob(brandToken = brandToken))

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>())
            .containsExactly(BrandInventoryAlertDigestJob(brandToken = brandToken))
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandInventoryAlertDigestJob>()).isEqualTo(0)
        assertThat(jobPublisher.getDelayedJobsByType<MaybeRunBrandInventoryAlertDigestJob>()).isEmpty()
    }

    @Test
    fun `burst of maybe-run jobs for one brand collapses to one immediate digest and one trailing fire`() {
        val brandToken = Token.generate<BRAND>()
        val job = MaybeRunBrandInventoryAlertDigestJob(brandToken = brandToken)

        repeat(3) {
            runMaybeRun(job)
        }

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>())
            .containsExactly(BrandInventoryAlertDigestJob(brandToken = brandToken))
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandInventoryAlertDigestJob>()).isEqualTo(1)
        assertThat(jobPublisher.getDelayedJobsByType<MaybeRunBrandInventoryAlertDigestJob>()).isEmpty()

        clock.advance(BrandInventoryAlertDigestConstants.WINDOW_MINUTES, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>())
            .containsExactly(BrandInventoryAlertDigestJob(brandToken = brandToken))
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandInventoryAlertDigestJob>()).isEqualTo(0)
    }

    @Test
    fun `maybe-run jobs for different brands publish separate digest jobs`() {
        val firstBrand = Token.generate<BRAND>()
        val secondBrand = Token.generate<BRAND>()

        runMaybeRun(MaybeRunBrandInventoryAlertDigestJob(brandToken = firstBrand))
        runMaybeRun(MaybeRunBrandInventoryAlertDigestJob(brandToken = secondBrand))

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>())
            .containsExactlyInAnyOrder(
                BrandInventoryAlertDigestJob(brandToken = firstBrand),
                BrandInventoryAlertDigestJob(brandToken = secondBrand),
            )
        assertThat(jobPublisher.getDelayedJobsByType<MaybeRunBrandInventoryAlertDigestJob>()).isEmpty()
    }

    @Test
    fun `trailing digest fire runs after the debounce window`() {
        val brandToken = Token.generate<BRAND>()
        val job = MaybeRunBrandInventoryAlertDigestJob(brandToken = brandToken)

        runMaybeRun(job)
        jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>()
        runMaybeRun(job)

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandInventoryAlertDigestJob>()).isEqualTo(1)

        clock.advance(BrandInventoryAlertDigestConstants.WINDOW_MINUTES, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.takePublishedJobs<BrandInventoryAlertDigestJob>())
            .containsExactly(BrandInventoryAlertDigestJob(brandToken = brandToken))
        assertThat(jobPublisher.delayedJobsInQueueCount<BrandInventoryAlertDigestJob>()).isEqualTo(0)
        assertThat(jobPublisher.getDelayedJobsByType<MaybeRunBrandInventoryAlertDigestJob>()).isEmpty()
    }

    private fun runMaybeRun(job: MaybeRunBrandInventoryAlertDigestJob) {
        assertThat(handler.handle(job)).isEqualTo(JobRun.done())
    }
}
