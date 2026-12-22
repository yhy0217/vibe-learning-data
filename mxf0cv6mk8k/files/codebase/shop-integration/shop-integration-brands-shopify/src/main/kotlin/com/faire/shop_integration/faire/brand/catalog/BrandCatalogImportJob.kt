package com.faire.shop_integration.faire.brand.catalog

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

private val SYNCHRONIZE_LOCK_DURATION_MAX: Duration = 10.minutes

internal data class BrandCatalogImportJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@Singleton
internal class BrandCatalogImportJobHandler @Inject private constructor(
    private val brandCatalogImportService: BrandCatalogImportService,
    private val lock: RefreshableGlobalLock,
    private val tokenScopingContext: TokenScopingContext<RETAILER_POS_BRAND_LINK>,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, BrandCatalogImportJob>() {
    override fun handleInTokenScope(job: BrandCatalogImportJob): JobRun {
        val lockName = generateLockName(job)

        val lockAcquisitionResult = lock.tryAcquire(lockName, SYNCHRONIZE_LOCK_DURATION_MAX) { lockRefresher ->
            brandCatalogImportService.importInBrandLinkScope(job.importToken) { lockRefresher.refreshLockOrThrow() }
        }

        return when (lockAcquisitionResult) {
            is LockAcquisitionResult.Held -> JobRun.done()
            is LockAcquisitionResult.NotAcquired -> JobRun.tryLater(
                message = "Unable to acquire lock $lockName",
                duration = SYNCHRONIZE_LOCK_DURATION_MAX.toJavaDuration(),
            )
            is LockAcquisitionResult.Expired -> JobRun.retry("Lock for $lockName expired.")
            is LockAcquisitionResult.Taken -> JobRun.retry("Lock for $lockName was lost.")
        }
    }
    override fun onDeadLettered(
        job: BrandCatalogImportJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        tokenScopingContext.inTokenScopedContext(job.identifierToken, false) {
            brandCatalogImportService.markFailedBeforeSendingToDLQ(job.importToken)
        }

        return defaultMetricTags
    }

    private fun generateLockName(job: BrandCatalogImportJob): String {
        return "${javaClass.simpleName}::${job.identifierToken}"
    }
}
