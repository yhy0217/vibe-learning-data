package com.faire.catalogs.products.purchasability

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.purchasability.jobs.BrandProductSetFirstPurchasableAtJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)
private const val MAX_PRODUCTS_TO_MAKE_NEW = 100

/**
 * Enqueued when a brand is activated to check whether any of their products need to be marked as purchasable at.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class BrandProductSetFirstPurchasableAtJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val productFetcher: CatalogProductFetcher,
) : JobHandler<BrandProductSetFirstPurchasableAtJob> {

    override fun handle(job: BrandProductSetFirstPurchasableAtJob): JobRun {
        val now = clock.currentDateTime()

        val allProductsToMakeNew = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findAllPublishedForSalesProductsWithoutFirstPurchasable(session, job.brandToken)
        }

        for (productChunk in allProductsToMakeNew.chunked(MAX_PRODUCTS_TO_MAKE_NEW)) {
            transactor.callPrimary { session ->
                val products = productFetcher.findMutableByTokens(session, productChunk)

                for (dbProduct in products) {
                    dbProduct.maybeSetFirstPurchasableAt(now)
                }

                logger.info("Set ${productChunk.size} products to NEW for Brand ${job.brandToken} as of $now")
            }
        }
        return JobRun.done()
    }
}
