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
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_CATALOG_IMPORT_LINK_BY_SKU_PAGE_SIZE
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.pipeline.BrandShopifyCatalogImportStageTracker.StageLoadResult
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@OperationalDoc(
    purpose = """
        Links one page of the brand's Shopify products to Faire product options by SKU per job, for a scalable
        Shopify catalog import. Matches are written before the cursor moves; replaying a page re-runs the matcher,
        which leaves existing matches unchanged.
    """,
    failureImpact = """
        The import stops linking by SKU. Retries resume at the saved cursor; after the last retry the import fails
        and the brand is emailed.
    """,
)
internal class BrandShopifyCatalogImportLinkBySkuJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val brandLinkScoping: BrandLinkScoping,
    private val tokenScopingContext: TokenScopingContext<RETAILER_POS_BRAND_LINK>,
    private val stageTracker: BrandShopifyCatalogImportStageTracker,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, BrandShopifyCatalogImportLinkBySkuJob>() {

    override fun handleInTokenScope(job: BrandShopifyCatalogImportLinkBySkuJob): JobRun {
        val pageResult = transactor.callPrimaryReadOnly { session ->
            when (val loaded = stageTracker.load(session, job.importToken, BrandShopifyCatalogImportStage.LINK_BY_SKU)) {
                is StageLoadResult.Stop -> PageResult.Stop(loaded.reason)
                is StageLoadResult.Proceed -> {
                    val dbProgress = loaded.dbProgress
                    stopReason(job, dbProgress.linkBySkuLastShopifyProductId, dbProgress.linkBySkuCompletedAt)
                        ?.let { PageResult.Stop(it) }
                        ?: readPage(session, job)
                }
            }
        }
        val page = when (pageResult) {
            is PageResult.Stop -> return JobRun.skip(pageResult.reason)
            is PageResult.Page -> pageResult
        }
        val shopifyProductIds = page.shopifyProductIds

        if (page.skus.isNotEmpty()) {
            brandProductOptionMatcher.runAutomaticSkuMatcher(brandLinkScoping.brandLinkId, page.skus)
        }

        return stageTracker.inStage(job.importToken, BrandShopifyCatalogImportStage.LINK_BY_SKU) { session, loaded ->
            val dbProgress = loaded.dbProgress
            stopReason(job, dbProgress.linkBySkuLastShopifyProductId, dbProgress.linkBySkuCompletedAt)
                ?.let { return@inStage JobRun.skip(it) }

            if (shopifyProductIds.isEmpty()) {
                dbProgress.linkBySkuCompletedAt = clock.currentDateTime()
                session.update(dbProgress)
                return@inStage JobRun.done("Linked ${dbProgress.linkBySkuProductCount} products by SKU.")
            }

            dbProgress.linkBySkuLastShopifyProductId = shopifyProductIds.last()
            dbProgress.linkBySkuProductCount += shopifyProductIds.size
            session.update(dbProgress)
            jobPublisher.publish(job.copy(lastShopifyProductId = dbProgress.linkBySkuLastShopifyProductId))
            JobRun.done("Read ${shopifyProductIds.size} products and ${page.skus.size} SKUs.")
        }
    }

    override fun onDeadLettered(
        job: BrandShopifyCatalogImportLinkBySkuJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        tokenScopingContext.inTokenScopedContext(job.identifierToken, false) {
            stageTracker.markStageFailed(
                importToken = job.importToken,
                stage = BrandShopifyCatalogImportStage.LINK_BY_SKU,
                message = "All retries failed, message sent to DLQ: ${jobRun.message}",
            )
        }

        return defaultMetricTags
    }

    private fun stopReason(job: BrandShopifyCatalogImportLinkBySkuJob, savedCursor: String?, completedAt: DateTime?): String? {
        return when {
            completedAt != null -> "Import ${job.importToken} already linked by SKU."
            job.lastShopifyProductId != savedCursor ->
                "Job cursor ${job.lastShopifyProductId} does not match the link by SKU cursor $savedCursor."
            else -> null
        }
    }

    private fun readPage(session: ReadSession, job: BrandShopifyCatalogImportLinkBySkuJob): PageResult.Page {
        val shopifyProductIds = PosProductQueries.findNonDeletedExternalIdsPage(
            session = session,
            posLinkId = brandLinkScoping.posLinkId,
            afterExternalId = job.lastShopifyProductId,
            maxResults = settings.get(SHOPIFY_CATALOG_IMPORT_LINK_BY_SKU_PAGE_SIZE),
        )
        val skus = PosProductOptionQueries.findNonBlankSkusOnProducts(
            session = session,
            posLinkId = brandLinkScoping.posLinkId,
            productExternalIds = shopifyProductIds,
        )
        return PageResult.Page(shopifyProductIds = shopifyProductIds, skus = skus)
    }

    private sealed interface PageResult {
        data class Stop(val reason: String) : PageResult

        data class Page(val shopifyProductIds: List<String>, val skus: Set<String>) : PageResult
    }
}
