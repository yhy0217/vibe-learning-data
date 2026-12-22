package com.faire.catalogs.bulk_products

import com.faire.api.BadRequestException
import com.faire.brand.InternalProductArrangementClient
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

internal data class OrderProductsJob(
    val importRunId: Id<DbCatalogsBulkProductImportRun>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class OrderProductsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val internalProductArrangementClient: InternalProductArrangementClient,
    private val shopPreferencesFetcher: ShopPreferencesFetcher,
) : JobHandler<OrderProductsJob> {

    override fun handle(job: OrderProductsJob): JobRun {
        val brandToken = transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, job.importRunId).brandToken
        }

        val useCustomProductSort = shopPreferencesFetcher.get(brandToken).useCustomProductSort ?: false
        if (!useCustomProductSort) return JobRun.done()

        val productTokensOfNewlyAddedProducts = transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.getNewProductTokens(session, job.importRunId)
        }

        if (productTokensOfNewlyAddedProducts.isEmpty()) return JobRun.done()

        try {
            internalProductArrangementClient.arrangeProductsTopDown(brandToken, productTokensOfNewlyAddedProducts)
        } catch (exception: BadRequestException) {
            val message = "Error in preserving product order for one bulk for DbBulkProductImportRun[${job.importRunId}]"
            logger.error(exception, message)
            return JobRun.retry(message, exception)
        }

        return JobRun.done()
    }
}
