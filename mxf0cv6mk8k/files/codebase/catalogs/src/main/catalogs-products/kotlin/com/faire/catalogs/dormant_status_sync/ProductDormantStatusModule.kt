package com.faire.catalogs.dormant_status_sync

import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.common.TokenType
import com.faire.core.dataimport.DataImportQueues
import com.faire.core.dataimport.ImportOperation
import com.faire.core.dataimport.ImportedDataset
import com.faire.core.dataimport.ImportedEntityJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.google.gson.JsonElement

private const val DATASET_NAME = "product_dormant_status"

private const val KEY_FIELD = "product_token"

private const val FRESHNESS_FIELD = "computed_at"

/**
 * The queues the warehouse already publishes to. They are named for the product option rather than
 * the product, which the dataset name cannot derive, so they are declared rather than derived.
 */
private const val UPSERT_QUEUE_NAME = "product-option-dormant-status-upsert"

private const val DELETE_QUEUE_NAME = "product-option-dormant-status-delete"

@DataSciencePublishedJob
internal data class ProductDormantStatusUpsertJob(
    override val records: List<Map<String, JsonElement>> = listOf(),
) : ImportedEntityJob

@DataSciencePublishedJob
internal data class ProductDormantStatusDeleteJob(
    override val records: List<Map<String, JsonElement>> = listOf(),
) : ImportedEntityJob

internal object ProductDormantStatusDatasets {
    val UPSERT: ImportedDataset =
        ImportedDataset.of<ProductDormantStatusUpsertJob, DbCatalogProductDormantStatus>(
            datasetName = DATASET_NAME,
            operation = ImportOperation.UPSERT,
            keyTokenType = TokenType.PRODUCT,
            productArea = ProductArea.PRODUCT_PURCHASABILITY,
            keyField = KEY_FIELD,
            freshnessField = FRESHNESS_FIELD,
            columns = setOf("is_dormant_eligible"),
            queueName = UPSERT_QUEUE_NAME,
        )

    val DELETE: ImportedDataset =
        ImportedDataset.of<ProductDormantStatusDeleteJob, DbCatalogProductDormantStatus>(
            datasetName = DATASET_NAME,
            operation = ImportOperation.DELETE,
            keyTokenType = TokenType.PRODUCT,
            productArea = ProductArea.PRODUCT_PURCHASABILITY,
            keyField = KEY_FIELD,
            freshnessField = FRESHNESS_FIELD,
            queueName = DELETE_QUEUE_NAME,
        )

    val ALL: List<ImportedDataset> = listOf(UPSERT, DELETE)
}

internal object ProductDormantStatusModule : KAbstractModule() {
    override fun configure() {
        for (dataset in ProductDormantStatusDatasets.ALL) {
            install(DataImportQueues.install(dataset))
        }
    }
}
