package com.faire.carts.brand_cart_details

import app.cash.backfila.client.BackfilaManagementClient
import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.CartSetting.RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS
import com.faire.carts.CartSetting.SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.BRAND_LEVEL_CHANGE
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.RETAILER_CART_UPDATE
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.SYSTEM_CART_UPDATE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.jobs.RunJobsSetter
import com.faire.persistence.FakeMysqlModule
import com.faire.persistence.redis.FakeRedisModule
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.faire.test.RunJobs
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.BeforeEachCallback
import java.util.concurrent.TimeUnit

/**
 * Basic test to check that everything is wired up correctly.
 * The actual debouncing logic is tested in DebouncerJobHandlerTest.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class RecomputeBrandCartDetailsJobHandlerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(TestJobPublisherModule())
            install(FakeMysqlModule)
            install(FakeRedisModule)
            install(DefaultSettingsModule())
            install(BrandCartDetailsRecomputeModule)
            install(TestSessionDataProviderModule())
            multibind<BeforeEachCallback>().to<RunJobsSetter>()
            bind<BrandCartDetailsComputer>().toInstance(mockk())
            bind<BackfilaManagementClient>().toInstance(mockk())
        }
    }

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `retailer recompute job publishes debounced job`() {
        val brandCartTokens = List(2) { Token.generate<BRAND_CART>() }.toSet()

        jobPublisher.publish(RetailerRecomputeBrandCartDetailsJob(brandCartTokens, RETAILER_CART_UPDATE))

        assertThat(jobPublisher.processJobOfType<DebouncedRecomputeBrandCartDetailsJob>().brandCartTokens)
            .containsExactlyInAnyOrderElementsOf(brandCartTokens)
    }

    @Test
    @RunJobs
    fun `system recompute job publishes debounced job`() {
        val brandCartTokens = List(2) { Token.generate<BRAND_CART>() }.toSet()

        jobPublisher.publish(SystemRecomputeBrandCartDetailsJob(brandCartTokens, BRAND_LEVEL_CHANGE))

        assertThat(jobPublisher.processJobOfType<DebouncedRecomputeBrandCartDetailsJob>().brandCartTokens)
            .containsExactlyInAnyOrderElementsOf(brandCartTokens)
    }

    @Test
    @RunJobs
    fun `retailer debounce seconds depends on RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS`() {
        settingsMutator.writeSingleValue(RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS, 5L)

        val job = RetailerRecomputeBrandCartDetailsJob(setOf(Token.generate<BRAND_CART>()), RETAILER_CART_UPDATE)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 1, delayedCount = 0)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(5, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 1, delayedCount = 0)

        settingsMutator.writeSingleValue(RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS, 10L)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(5, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(5, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 1, delayedCount = 0)
    }

    @Test
    @RunJobs
    fun `system debounce seconds depends on SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS`() {
        settingsMutator.writeSingleValue(SYSTEM_RECOMPUTE_BRAND_CART_DETAILS_JOB_DEBOUNCE_SECONDS, 60L)

        val job = SystemRecomputeBrandCartDetailsJob(setOf(Token.generate<BRAND_CART>()), SYSTEM_CART_UPDATE)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 1, delayedCount = 0)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(30, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(30, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 1, delayedCount = 0)
    }

    @Test
    @RunJobs
    fun `retailer origin is propagated to debounced job`() {
        val brandCartTokens = List(2) { Token.generate<BRAND_CART>() }.toSet()

        jobPublisher.publish(RetailerRecomputeBrandCartDetailsJob(brandCartTokens, RETAILER_CART_UPDATE))

        assertThat(jobPublisher.processJobOfType<DebouncedRecomputeBrandCartDetailsJob>().origin)
            .isEqualTo(RETAILER_CART_UPDATE)
    }

    @Test
    @RunJobs
    fun `system origin is propagated to debounced job`() {
        val brandCartTokens = List(2) { Token.generate<BRAND_CART>() }.toSet()

        jobPublisher.publish(SystemRecomputeBrandCartDetailsJob(brandCartTokens, BRAND_LEVEL_CHANGE))

        assertThat(jobPublisher.processJobOfType<DebouncedRecomputeBrandCartDetailsJob>().origin)
            .isEqualTo(BRAND_LEVEL_CHANGE)
    }

    private fun assertJobPublished(processedCount: Int, delayedCount: Int = 0) {
        assertThat(jobPublisher.takePublishedJobs<DebouncedRecomputeBrandCartDetailsJob>()).hasSize(processedCount)
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedRecomputeBrandCartDetailsJob>()).isEqualTo(delayedCount)
    }
}
