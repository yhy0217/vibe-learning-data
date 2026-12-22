@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.collection_bulk_add_products.service

import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsPartitionJob
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Schedules an emailed bulk add products export as a batch operation that [CollectionBulkAddProductsPartitionJob]
 * fills with one item and chunk per catalog partition.
 */
@Singleton
internal class CollectionBulkAddProductsExportScheduler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val jobPublisher: JobPublisher,
) {
    fun schedule(brandToken: Token<BRAND>, userToken: Token<USER>): Token<BATCH_OPERATION> {
        if (isExportInProgress(brandToken, userToken)) {
            throw tooManyRequests("Another bulk add products export is in progress")
        }

        val batchOperationToken = transactor.callPrimary { session ->
            batchOperationFactory.create(session, userToken).token
        }
        jobPublisher.publish(CollectionBulkAddProductsPartitionJob(brandToken, batchOperationToken))
        return batchOperationToken
    }

    private fun isExportInProgress(brandToken: Token<BRAND>, userToken: Token<USER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportChunkQueries.asyncExportInProgressExistsForBrandAndUser(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                isItemOfKind = { itemToken ->
                    BulkProductExportChunkKindResolver.resolveKind(itemToken) ==
                        BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS
                },
                createdAfter = clock.currentDateTime().minusMinutes(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES)),
            )
        }
    }
}
