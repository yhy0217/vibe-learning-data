package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_PUSHER_TASK
import com.faire.shop_integration.util.toJavaInstant
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration.Companion.minutes

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

/**
 * This job is keyed off the brand, and not the brand link, because we shouldn't have multiple sources of truth
 * pushing inventory numbers to Faire. It would not be possible to reconcile which updates should take precedence.
 */
internal data class FaireBrandInventoryPusherJob(
    override val identifierToken: Token<BRAND>,
    override val syncAll: Boolean = false,
    val triggeredBy: InventoryPushType = INVENTORY_PUSHER_TASK,
) : SyncJob<BRAND>

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class FaireBrandInventoryPusherJobHandler @Inject internal constructor(
    private val timestampIteratorManager: TimestampIteratorManager,
    private val faireInventoryUpdater: FaireInventoryUpdater,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
) : SyncJobHandler<BRAND, FaireBrandInventoryPusherJob>(
    syncConfig = FaireBrandInventoryPusherConfig,
) {
    override fun handleSyncJob(job: FaireBrandInventoryPusherJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        val nextMinTime = if (job.syncAll) {
            null
        } else {
            timestampIteratorManager.getNextMinTime(job, syncConfig.uniqueIdentifierName)
        }

        faireInventoryUpdater.updateAfterPaginated(
            after = nextMinTime,
            triggeredBy = job.triggeredBy,
            // Refresh the lock after each page so the job isn't picked up by another worker while
            // we are still processing. Each page is expected to complete well within the lock timeout.
            onPagePushed = { lockRefresher.refreshLockOrThrow() },
            // Only advance the timestamp cursor once all pages sharing the same maxUpdatedAt have
            // been pushed. Calling iterateForward on every page is unsafe: its MIN_STEP logic can
            // push the stored cursor past the current timestamp, causing a strict updatedAt >
            // predicate on restart to skip remaining rows that share that timestamp.
            onTimestampDrained = { maxUpdatedAt ->
                timestampIteratorManager.iterateForward(job, syncConfig.uniqueIdentifierName, maxUpdatedAt.toJavaInstant())
            },
        )

        return JobRun.done()
    }

    override fun handleNotAcquired(reason: String, job: FaireBrandInventoryPusherJob): JobRun {
        if (!job.syncAll) {
            return super.handleNotAcquired(reason, job)
        }
        logger.info { "Full inventory push for ${job.identifierToken} hit a held lock: $reason. Republishing it." }
        jobPublisher.delayedPublish(
            job = job,
            publishAt = clock.currentDateTime().plus((lockDuration + REPUBLISH_AFTER_LOCK_EXPIRY).inWholeMilliseconds),
        )
        return JobRun.skip("Republished full inventory push for ${job.identifierToken}")
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 500
        val REPUBLISH_AFTER_LOCK_EXPIRY = 1.minutes
    }
}
