package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.time.Duration.Companion.minutes

private val INVENTORY_PUSH_LOCK_DURATION = 10.minutes
private val INVENTORY_PUSH_TRY_LATER_DURATION: Duration = Duration.ofMinutes(1)

internal data class PushFaireBrandInventoryForPosOptionsByProductJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val productToken: Token<PRODUCT>,
    val posProductOptionIds: List<Id<DbPosProductOption>>,
    val triggeredBy: FaireInventoryUpdater.InventoryPushType,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class PushFaireBrandInventoryForPosOptionsByProductJobHandler @Inject internal constructor(
    private val faireInventoryUpdater: FaireInventoryUpdater,
    private val jobLocker: JobLocker,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushFaireBrandInventoryForPosOptionsByProductJob>() {
    override fun handleInTokenScope(job: PushFaireBrandInventoryForPosOptionsByProductJob): JobRun {
        return jobLocker.getLockAndDoWork(
            lockName = "PushFaireBrandInventoryForPosOptionsByProduct:${job.productToken}",
            lockDuration = INVENTORY_PUSH_LOCK_DURATION,
            handleNotAcquired = { reason ->
                JobRun.tryLater(
                    message = "Could not acquire lock: $reason",
                    duration = INVENTORY_PUSH_TRY_LATER_DURATION,
                )
            },
        ) {
            try {
                faireInventoryUpdater.updatePosProductOptionIds(job.posProductOptionIds, job.triggeredBy)
            } catch (e: ApiFailureException) {
                if (e.failure.reason == ApiFailureReason.CONFLICT) {
                    return@getLockAndDoWork JobRun.retry("Retrying job due to 409 CONFLICT")
                }
                throw e
            }
            JobRun.done()
        }
    }
}
