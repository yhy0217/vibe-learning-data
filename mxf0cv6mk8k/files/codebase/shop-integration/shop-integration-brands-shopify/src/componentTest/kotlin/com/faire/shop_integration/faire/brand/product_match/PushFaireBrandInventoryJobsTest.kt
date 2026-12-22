package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Duration

private val BRAND_LINK_TOKEN = "rposbl_123".toToken<RETAILER_POS_BRAND_LINK>()
private val PRODUCT_TOKEN = "p_123".toToken<PRODUCT>()

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class PushFaireBrandInventoryJobsTest {
    @Test
    fun `dispatcher fans out a per-product inventory push job per matched product`() {
        val optionIdOne = 1.toId<DbPosProductOption>()
        val optionIdTwo = 2.toId<DbPosProductOption>()
        val optionIdThree = 3.toId<DbPosProductOption>()
        val optionIds = listOf(optionIdOne, optionIdTwo, optionIdThree)
        val productTokenOne = "p_1".toToken<PRODUCT>()
        val productTokenTwo = "p_2".toToken<PRODUCT>()
        val faireInventoryUpdater = mockk<FaireInventoryUpdater>()
        val jobPublisher = NoopJobPublisher()
        val handler = PushFaireBrandInventoryForPosOptionsJobHandler(
            faireInventoryUpdater = faireInventoryUpdater,
            jobPublisher = jobPublisher,
        )
        val job = pushForPosOptionsJob(posProductOptionIds = optionIds)

        every { faireInventoryUpdater.shouldPushInventoryForBrandLink() } returns true
        every { faireInventoryUpdater.groupPosOptionIdsByProduct(optionIds) } returns mapOf(
            productTokenOne to listOf(optionIdOne, optionIdTwo),
            productTokenTwo to listOf(optionIdThree),
        )

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()).hasSize(2)

        val publishedJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()
        val jobsByProductToken = publishedJobs.associateBy { it.productToken }

        with(jobsByProductToken.getValue(productTokenOne)) {
            assertThat(identifierToken).isEqualTo(job.identifierToken)
            assertThat(posProductOptionIds).containsExactly(optionIdOne, optionIdTwo)
            assertThat(triggeredBy).isEqualTo(job.triggeredBy)
        }
        with(jobsByProductToken.getValue(productTokenTwo)) {
            assertThat(identifierToken).isEqualTo(job.identifierToken)
            assertThat(posProductOptionIds).containsExactly(optionIdThree)
            assertThat(triggeredBy).isEqualTo(job.triggeredBy)
        }
    }

    @Test
    fun `dispatcher does not enqueue by-product jobs when inventory push is disabled`() {
        val optionIds = listOf(1.toId<DbPosProductOption>())
        val faireInventoryUpdater = mockk<FaireInventoryUpdater>()
        val jobPublisher = NoopJobPublisher()
        val handler = PushFaireBrandInventoryForPosOptionsJobHandler(
            faireInventoryUpdater = faireInventoryUpdater,
            jobPublisher = jobPublisher,
        )
        val job = pushForPosOptionsJob(posProductOptionIds = optionIds)

        every { faireInventoryUpdater.shouldPushInventoryForBrandLink() } returns false

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsByProductJob>()).isEmpty()
    }

    @Test
    fun `per-product handler updates inventory under lock and completes`() {
        val faireInventoryUpdater = mockk<FaireInventoryUpdater>()
        val jobLocker = CapturingJobLocker()
        val handler = PushFaireBrandInventoryForPosOptionsByProductJobHandler(
            faireInventoryUpdater = faireInventoryUpdater,
            jobLocker = jobLocker,
        )
        val job = pushForProductJob()
        var updateCallCount = 0

        every { faireInventoryUpdater.updatePosProductOptionIds(job.posProductOptionIds, job.triggeredBy) } answers {
            updateCallCount++
            Unit
        }

        val jobRun = handler.handleInTokenScope(job)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.DONE)
            assertThat(message).isNull()
        }
        assertThat(jobLocker.lockName).isEqualTo("PushFaireBrandInventoryForPosOptionsByProduct:${job.productToken}")
        assertThat(updateCallCount).isEqualTo(1)
    }

    @Test
    fun `per-product handler retries later when product lock cannot be acquired`() {
        val faireInventoryUpdater = mockk<FaireInventoryUpdater>()
        val jobLocker = CapturingJobLocker(
            shouldAcquireLock = false,
            lockFailureReason = "CouldNotLock",
        )
        val handler = PushFaireBrandInventoryForPosOptionsByProductJobHandler(
            faireInventoryUpdater = faireInventoryUpdater,
            jobLocker = jobLocker,
        )
        val job = pushForProductJob()
        var updateCallCount = 0

        every { faireInventoryUpdater.updatePosProductOptionIds(any(), any()) } answers {
            updateCallCount++
            Unit
        }

        val jobRun = handler.handleInTokenScope(job)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.NOT_READY)
            assertThat(message).isEqualTo("Could not acquire lock: CouldNotLock")
            assertThat(minRetryDelaySeconds).isEqualTo(60)
        }
        assertThat(updateCallCount).isEqualTo(0)
    }

    @Test
    fun `per-product handler retries immediately when Faire returns conflict`() {
        val faireInventoryUpdater = mockk<FaireInventoryUpdater>()
        val jobLocker = CapturingJobLocker()
        val handler = PushFaireBrandInventoryForPosOptionsByProductJobHandler(
            faireInventoryUpdater = faireInventoryUpdater,
            jobLocker = jobLocker,
        )
        val job = pushForProductJob()

        every { faireInventoryUpdater.updatePosProductOptionIds(job.posProductOptionIds, job.triggeredBy) } throws ApiFailureException(
            ApiFailure(reason = ApiFailureReason.CONFLICT),
        )

        val jobRun = handler.handleInTokenScope(job)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.RETRY)
            assertThat(message).isEqualTo("Retrying job due to 409 CONFLICT")
        }
    }

    private fun pushForPosOptionsJob(
        posProductOptionIds: List<Id<DbPosProductOption>>,
    ): PushFaireBrandInventoryForPosOptionsJob {
        return PushFaireBrandInventoryForPosOptionsJob(
            identifierToken = BRAND_LINK_TOKEN,
            posProductOptionIds = posProductOptionIds,
            triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
        )
    }

    private fun pushForProductJob(): PushFaireBrandInventoryForPosOptionsByProductJob {
        return PushFaireBrandInventoryForPosOptionsByProductJob(
            identifierToken = BRAND_LINK_TOKEN,
            productToken = PRODUCT_TOKEN,
            posProductOptionIds = listOf(1.toId()),
            triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
        )
    }

    private class CapturingJobLocker(
        private val shouldAcquireLock: Boolean = true,
        private val lockFailureReason: String = "CouldNotLock",
    ) : JobLocker {
        var lockName: String? = null

        override fun getLockAndDoWork(
            lockName: String,
            lockDuration: Duration,
            handleNotAcquired: (String) -> JobRun,
            work: (JobLocker.LockRefresher) -> JobRun,
        ): JobRun {
            this.lockName = lockName
            return if (shouldAcquireLock) {
                work(JobLocker.LockRefresher { })
            } else {
                handleNotAcquired(lockFailureReason)
            }
        }
    }
}
