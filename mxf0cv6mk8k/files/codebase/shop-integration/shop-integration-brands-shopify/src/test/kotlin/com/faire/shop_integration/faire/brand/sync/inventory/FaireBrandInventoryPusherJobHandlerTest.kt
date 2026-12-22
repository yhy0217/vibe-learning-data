package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.NoopJobPublisher
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class FaireBrandInventoryPusherJobHandlerTest {
    private val now = DateTime.parse("2026-11-27T12:00:00.000Z")
    private val jobPublisher = NoopJobPublisher()

    private val handler = FaireBrandInventoryPusherJobHandler(
        timestampIteratorManager = mockk<TimestampIteratorManager>(),
        faireInventoryUpdater = mockk<FaireInventoryUpdater>(),
        jobPublisher = jobPublisher,
        clock = TestClock(now),
    )

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `a full push that cannot get the lock is published again after the lock expires`() {
        val job = FaireBrandInventoryPusherJob(identifierToken = brandToken, syncAll = true)

        val jobRun = handler.handleNotAcquired(reason = "lock held", job = job)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Republished full inventory push for $brandToken")
        val republished = jobPublisher.getDelayedJobsByType<FaireBrandInventoryPusherJob>().single()
        assertThat(republished.job).isEqualTo(job)
        assertThat(republished.publishAt.millis)
            .isEqualTo(now.millis + (JobLocker.DEFAULT_LOCK_DURATION + 1.minutes).inWholeMilliseconds)
    }

    @Test
    fun `an incremental push that cannot get the lock is skipped and not published again`() {
        val job = FaireBrandInventoryPusherJob(identifierToken = brandToken, syncAll = false)

        val jobRun = handler.handleNotAcquired(reason = "lock held", job = job)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.jobsPublished).isEmpty()
    }
}
