package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Basic test that the Maybe-job handler is wired up correctly: per-option debounce via Redis,
 * with the debounce period read from [INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS]. The
 * full debouncer state machine is exercised by `DebouncerJobHandlerTest`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class MaybeRecomputeOptionInventorySignalsJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    @RunJobs
    fun `publishes RecomputeOptionInventorySignalsJob immediately for fresh token`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        jobPublisher.publish(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken)))

        assertThat(jobPublisher.takePublishedJobs<RecomputeOptionInventorySignalsJob>())
            .containsExactly(RecomputeOptionInventorySignalsJob(productOptionToken = optionToken))
        assertThat(jobPublisher.delayedJobsInQueueCount<RecomputeOptionInventorySignalsJob>()).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `dedups republish within debounce window`() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS, 10)
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val job = MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken))

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 1, delayedCount = 0)

        // Second publish lands inside the debounce window: not fired immediately; queued for the
        // future fire instead.
        jobPublisher.publish(job)
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(10, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 1, delayedCount = 0)
    }

    @Test
    @RunJobs
    fun `debounce period reads from INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS`() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS, 5)
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val job = MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken))

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 1, delayedCount = 0)

        jobPublisher.publish(job)
        assertJobPublished(processedCount = 0, delayedCount = 1)

        clock.advance(5, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        assertJobPublished(processedCount = 1, delayedCount = 0)
    }

    private fun assertJobPublished(processedCount: Int, delayedCount: Int = 0) {
        assertThat(jobPublisher.takePublishedJobs<RecomputeOptionInventorySignalsJob>()).hasSize(processedCount)
        assertThat(jobPublisher.delayedJobsInQueueCount<RecomputeOptionInventorySignalsJob>()).isEqualTo(delayedCount)
    }
}
