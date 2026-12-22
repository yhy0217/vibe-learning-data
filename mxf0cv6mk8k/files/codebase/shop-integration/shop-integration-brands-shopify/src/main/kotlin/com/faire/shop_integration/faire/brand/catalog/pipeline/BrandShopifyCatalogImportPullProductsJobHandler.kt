package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.faire.brand.catalog.pipeline.BrandShopifyCatalogImportStageTracker.StageLoadResult
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullerService
import com.faire.shop_integration.syncpos.shopify.product.JobSource
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val STATES_TO_START = setOf(BrandCatalogImportState.CREATED, BrandCatalogImportState.RETRY)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@OperationalDoc(
    purpose = """
        Pulls one Shopify product page per job for a scalable Shopify catalog import. The page position is Shopify's
        cursor for a query pinned to the store's pull iterator as the import started, so products sharing one
        `updatedAt` second never shift a page. The store iterator only moves once every page is saved, and never
        backwards.
    """,
    failureImpact = """
        The import stops pulling products from Shopify. Retries resume at the saved cursor; after the last retry the
        import fails and the brand is emailed.
    """,
)
internal class BrandShopifyCatalogImportPullProductsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val brandLinkScoping: BrandLinkScoping,
    private val posLinkScoping: PosLinkScoping,
    private val tokenScopingContext: TokenScopingContext<RETAILER_POS_BRAND_LINK>,
    private val stageTracker: BrandShopifyCatalogImportStageTracker,
    private val shopifyProductPullerService: ShopifyProductPullerService,
    private val timestampIteratorManager: TimestampIteratorManager,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, BrandShopifyCatalogImportPullProductsJob>() {

    override fun handleInTokenScope(job: BrandShopifyCatalogImportPullProductsJob): JobRun {
        val updatedSince = when (val start = startPage(job)) {
            is PageStart.Stop -> return JobRun.skip(start.reason)
            is PageStart.Pull -> start.updatedSince
        }

        val page = posLinkScoping.inTokenScopedContext(brandLinkScoping.posLinkToken, false) {
            if (job.shopifyCursor == null) {
                shopifyProductPullerService.synchronizeProductDeletesSinceLastSyncTime(
                    posLinkToken = brandLinkScoping.posLinkToken,
                    lockRefreshLambda = {},
                )
            }
            shopifyProductPullerService.pullProductUpdates(
                posLinkToken = brandLinkScoping.posLinkToken,
                posLinkId = brandLinkScoping.posLinkId,
                updatedAtMin = updatedSince,
                cursor = job.shopifyCursor,
            )
        }

        return stageTracker.inStage(job.importToken, BrandShopifyCatalogImportStage.PULL_PRODUCTS) { session, loaded ->
            staleCursorReason(job, loaded.dbProgress.pullProductsShopifyCursor)?.let { return@inStage JobRun.skip(it) }

            val dbProgress = loaded.dbProgress
            dbProgress.pullProductsUpdatedSince = updatedSince
            dbProgress.pullProductsProductCount += page.totalPulledProducts.toInt()
            dbProgress.pullProductsMaxUpdatedAt = listOfNotNull(dbProgress.pullProductsMaxUpdatedAt, page.maxUpdatedAt).maxOrNull()

            if (page.pageInfo.hasNextPage) {
                val nextCursor = checkNotNull(page.pageInfo.endCursor) { "Shopify returned a next page without a cursor." }
                dbProgress.pullProductsShopifyCursor = nextCursor
                session.update(dbProgress)
                jobPublisher.publish(job.copy(shopifyCursor = nextCursor))
                return@inStage JobRun.done("Pulled ${page.totalPulledProducts} products.")
            }

            advanceStoreIterator(session, dbProgress.pullProductsMaxUpdatedAt)
            loaded.dbImport.markPulledFromShopify()
            session.update(loaded.dbImport)
            dbProgress.pullProductsCompletedAt = clock.currentDateTime()
            dbProgress.currentStage = BrandShopifyCatalogImportStage.LINK_BY_SKU
            session.update(dbProgress)
            jobPublisher.publish(
                BrandShopifyCatalogImportLinkBySkuJob(
                    identifierToken = job.identifierToken,
                    importToken = job.importToken,
                    lastShopifyProductId = null,
                ),
            )
            JobRun.done("Pulled ${dbProgress.pullProductsProductCount} products.")
        }
    }

    override fun onDeadLettered(
        job: BrandShopifyCatalogImportPullProductsJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        tokenScopingContext.inTokenScopedContext(job.identifierToken, false) {
            stageTracker.markStageFailed(
                importToken = job.importToken,
                stage = BrandShopifyCatalogImportStage.PULL_PRODUCTS,
                message = "All retries failed, message sent to DLQ: ${jobRun.message}",
            )
        }

        return defaultMetricTags
    }

    private fun startPage(job: BrandShopifyCatalogImportPullProductsJob): PageStart {
        return transactor.callPrimary { session ->
            when (val loaded = stageTracker.load(session, job.importToken, BrandShopifyCatalogImportStage.PULL_PRODUCTS)) {
                is StageLoadResult.Stop -> PageStart.Stop(loaded.reason)
                is StageLoadResult.Proceed -> {
                    val staleReason = staleCursorReason(job, loaded.dbProgress.pullProductsShopifyCursor)
                    when {
                        staleReason != null -> PageStart.Stop(staleReason)
                        job.shopifyCursor == null -> {
                            markPulling(session, loaded.dbImport)
                            PageStart.Pull(updatedSince = storeIteratorNextMinTime(session))
                        }
                        else -> PageStart.Pull(updatedSince = loaded.dbProgress.pullProductsUpdatedSince)
                    }
                }
            }
        }
    }

    private fun markPulling(session: WriteSession, dbImport: DbBrandCatalogImport) {
        if (dbImport.state in STATES_TO_START) {
            dbImport.markStarted()
        }
        dbImport.markPullingFromShopify()
        session.update(dbImport)
    }

    private fun staleCursorReason(job: BrandShopifyCatalogImportPullProductsJob, savedCursor: String?): String? {
        return if (job.shopifyCursor == savedCursor) {
            null
        } else {
            "Job cursor ${job.shopifyCursor} does not match the pull products cursor $savedCursor."
        }
    }

    private fun advanceStoreIterator(session: ReadSession, newestUpdatedAt: Instant?) {
        if (newestUpdatedAt == null) return

        val coveredThrough = newestUpdatedAt.minus(TimestampIteratorManager.MIN_LAG_INTERVAL)
        val current = storeIteratorNextMinTime(session)
        if (current == null || coveredThrough.isAfter(current)) {
            timestampIteratorManager.setForwardWithLag(
                job = ShopifyProductPullerJob(identifierToken = brandLinkScoping.posLinkToken, source = JobSource.CATALOG_IMPORT),
                iteratorName = ShopifyProductPullerConfig.uniqueIdentifierName,
                newestEntityUpdatedAt = newestUpdatedAt,
            )
        }
    }

    private fun storeIteratorNextMinTime(session: ReadSession): Instant? {
        return TimestampIteratorQueries.nextMinTimeByIdentifierTokenAndName(
            session = session,
            token = brandLinkScoping.posLinkToken,
            name = ShopifyProductPullerConfig.uniqueIdentifierName,
        )
    }

    private sealed interface PageStart {
        data class Stop(val reason: String) : PageStart

        data class Pull(val updatedSince: Instant?) : PageStart
    }
}
