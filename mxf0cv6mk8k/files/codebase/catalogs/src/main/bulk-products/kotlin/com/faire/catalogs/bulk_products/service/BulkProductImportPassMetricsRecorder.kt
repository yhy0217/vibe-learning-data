package com.faire.catalogs.bulk_products.service

import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.CALLER
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.MODE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.OUTCOME
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.REQUISITION_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.CLEAN
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.FILE_INVALID
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.ROW_ERRORS
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.RequisitionType
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassTimeToCleanMetric
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportPassCaller
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.USER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.external.BatchOperationQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.users.InternalUserIdentityClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class BulkProductImportPassMetricsRecorder @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val internalUserIdentityClient: InternalUserIdentityClient,
    private val internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient,
) {
    fun recordSuccessfulPass(
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        completedBatchOperationToken: Token<BATCH_OPERATION>,
    ) {
        recordPass(importRunId, completedBatchOperationToken) { session ->
            if (CatalogsBulkProductImportRunLogQueries.hasRowErrors(session, importRunId)) {
                ROW_ERRORS
            } else {
                CLEAN
            }
        }
    }

    fun recordFailedPass(
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        completedBatchOperationToken: Token<BATCH_OPERATION>,
    ) {
        recordPass(importRunId, completedBatchOperationToken) { _ -> FILE_INVALID }
    }

    private fun recordPass(
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        completedBatchOperationToken: Token<BATCH_OPERATION>,
        outcomeForPass: (ReadSession) -> BulkProductImportPassMetric.Outcome,
    ) {
        try {
            val passRun = transactor.callPrimary { session ->
                val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
                if (dbRun.batchOperationToken != completedBatchOperationToken) {
                    return@callPrimary null
                }
                val dbBatchOperation = BatchOperationQueries.findByTokenOrNull(session, completedBatchOperationToken)
                val outcome = outcomeForPass(session)
                val mode = if (dbRun.resolvedMode == COMMIT) COMMIT else DRY_RUN
                PassRun(
                    importType = dbRun.type,
                    batchUserToken = dbBatchOperation?.userToken ?: dbRun.userToken,
                    requisitionToken = dbRun.brandCatalogUpdateRequisitionToken,
                    outcome = outcome,
                    mode = mode,
                    timeToCleanMs = dbBatchOperation
                        ?.takeIf { outcome == CLEAN && mode == DRY_RUN }
                        ?.let { clock.currentTimeMillis() - it.createdAt.millis },
                )
            } ?: return

            val sample = PassSample(
                outcome = passRun.outcome,
                mode = passRun.mode,
                caller = BulkProductImportPassCaller.resolve(
                    importType = passRun.importType,
                    userToken = passRun.batchUserToken,
                    robotUserToken = internalUserIdentityClient.robotUserToken,
                    isEmployee = passRun.batchUserToken?.let { internalUserIdentityClient.getEmployeeStatus(it) },
                ),
                requisitionType = requisitionTypeOf(
                    passRun.requisitionToken?.let { requisitionToken ->
                        internalBrandCatalogUpdateRequisitionClient.getRequisition(requisitionToken)?.type
                    },
                ),
                timeToCleanMs = passRun.timeToCleanMs,
            )

            BulkProductImportPassMetric.increment(
                OUTCOME withValue sample.outcome,
                MODE withValue sample.mode,
                CALLER withValue sample.caller,
                REQUISITION_TYPE withValue sample.requisitionType,
            )
            if (sample.timeToCleanMs != null) {
                BulkProductImportPassTimeToCleanMetric.record(
                    sample.timeToCleanMs,
                    BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue sample.caller,
                    BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue sample.requisitionType,
                )
            }
        } catch (exception: Exception) {
            logger.warn(exception, "Failed to record bulk product import pass metrics")
        }
    }

    private fun requisitionTypeOf(
        type: BrandCatalogUpdateRequisition.Type?,
    ): RequisitionType = when (type) {
        null -> RequisitionType.NONE
        BrandCatalogUpdateRequisition.Type.UPDATE_EXISTING_PRODUCTS -> RequisitionType.UPDATE_EXISTING_PRODUCTS
        else -> RequisitionType.OTHER
    }

    private data class PassRun(
        val importType: ImportType,
        val batchUserToken: Token<USER>?,
        val requisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        val outcome: BulkProductImportPassMetric.Outcome,
        val mode: Mode,
        val timeToCleanMs: Long?,
    )

    private data class PassSample(
        val outcome: BulkProductImportPassMetric.Outcome,
        val mode: Mode,
        val caller: BulkProductImportPassMetric.Caller,
        val requisitionType: RequisitionType,
        val timeToCleanMs: Long?,
    )
}
