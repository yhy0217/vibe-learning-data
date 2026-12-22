package com.faire.catalogs.products

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.jobs.DeleteAllBrandProductsJob
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)
private const val BATCH_SIZE = 20

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class DeleteAllBrandProductsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productChangeSourceContext: ProductChangeSourceContext,
) : JobHandler<DeleteAllBrandProductsJob> {
    override fun handle(job: DeleteAllBrandProductsJob): JobRun {
        val brandToken = job.brandToken

        logger.warn("Beginning to delete all products for brand $brandToken")
        var numDeletedProducts = 0

        do {
            val numNewlyDeletedProducts =
                deleteProductsInStandaloneTransaction(brandToken, job.changeSource, BATCH_SIZE)
            numDeletedProducts += numNewlyDeletedProducts
        } while (numNewlyDeletedProducts > 0)

        logger.warn(
            "Deleted $numDeletedProducts product${if (numDeletedProducts > 1) "s" else ""} for brand $brandToken",
        )
        return JobRun.done()
    }

    /**
     * Deletes up to [numProductsToDelete] random non-deleted products for [brandToken] in a standalone transaction.
     */
    private fun deleteProductsInStandaloneTransaction(
        brandToken: Token<BRAND>,
        changeSource: ProductCreationSource,
        numProductsToDelete: Int,
    ): Int {
        val deletedProductTokens = transactor.callPrimary { session ->
            val productTokens =
                productFetcher.findUndeletedProductTokensForBrand(session, brandToken, numProductsToDelete)
            val dbProducts = productFetcher.findMutableByTokens(session, productTokens)
            if (dbProducts.isNotEmpty()) {
                productChangeSourceContext.withChangeSource(changeSource) {
                    for (dbProduct in dbProducts) {
                        productLifecycleStateService.deleteProduct(session, dbProduct)
                    }
                }
            }
            productTokens
        }

        return deletedProductTokens.size
    }
}
