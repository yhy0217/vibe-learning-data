package com.faire.shop_integration.faire.brand.sync.product

import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.syncjobs.jobs.SyncJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@Singleton
internal class FaireBrandProductPullerJobHandler @Inject internal constructor(
    private val timestampIteratorManager: TimestampIteratorManager,
    private val brandLinkScoping: BrandLinkScoping,
    private val faireBrandProductPuller: FaireBrandProductPuller,
) : SyncJobHandler<BRAND, ProductPullerJob>(
    syncConfig = FaireBrandProductPullerConfig,
) {
    override fun handleSyncJob(job: ProductPullerJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        val brandToken = brandLinkScoping.faireBrandToken

        val updatedAtMin = if (job.syncAll) {
            null
        } else {
            timestampIteratorManager.getNextMinTime(job, syncConfig.uniqueIdentifierName)
        }

        faireBrandProductPuller.pullProducts(
            brandToken = brandToken,
            updatedAtMin = updatedAtMin,
            runAfterEachPage = lockRefresher::refreshLockOrThrow,
            onPersistedProducts = { persistedProducts ->
                moveTimestampIteratorForward(persistedProducts, job)
            },
        )

        return JobRun.done()
    }

    private fun moveTimestampIteratorForward(
        persistedProducts: List<FaireBrandProductPuller.PersistedProductData>,
        job: ProductPullerJob,
    ) {
        val maxUpdatedAt = persistedProducts.maxOf { it.faireUpdatedAt }
        timestampIteratorManager.setForwardWithLag(job, syncConfig.uniqueIdentifierName, maxUpdatedAt)
    }
}
