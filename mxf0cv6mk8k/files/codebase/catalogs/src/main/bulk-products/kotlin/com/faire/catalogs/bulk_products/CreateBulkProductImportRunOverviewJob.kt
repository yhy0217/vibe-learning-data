package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverviewTable
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportRunOutcomeRecorder
import com.faire.catalogs.bulk_products.service.CompletedImportRunOutcome
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CreateBulkProductImportRunOverviewJob(
    val importRunId: Id<DbCatalogsBulkProductImportRun>,
    val batchOperationToken: Token<BATCH_OPERATION>? = null,
) : MqJob

private data class CompletedRunSnapshot(
    val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    val brandToken: Token<BRAND>,
    val uploadedImageCount: Long,
    val outcome: CompletedImportRunOutcome,
)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CreateBulkProductImportRunOverviewJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val bulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory,
    private val settings: Settings,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) : JobHandler<CreateBulkProductImportRunOverviewJob> {

    override fun handle(job: CreateBulkProductImportRunOverviewJob): JobRun {
        val (jobRun, completedRunOutcome) = transactor.callPrimary { session ->
            val dbRun = session.lockForUpdate(CatalogsBulkProductImportRunQueries.findById(session, job.importRunId))
            if (dbRun.status != PENDING && dbRun.status != COMPLETE) {
                return@callPrimary JobRun.skip() to null
            }
            if (job.batchOperationToken != null && dbRun.batchOperationToken != job.batchOperationToken) {
                return@callPrimary JobRun.skip() to null
            }

            val computedOverview = CatalogsBulkProductImportRunQueries.computeImportRunOverviewCounts(
                session = session,
                importRun = dbRun,
                fileLevelNotesAtRunLevel = settings.get(dbRun.brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008),
            )
            val existingOverview = session.createYawnCriteria(DbCatalogsBulkProductImportRunOverviewTable) { overviews ->
                val importRuns = join(overviews.bulkProductImportRun)
                addEq(importRuns.id, job.importRunId)
            }.uniqueResult()

            if (existingOverview != null) {
                session.delete(existingOverview)
                session.flush()
            }

            bulkProductImportRunOverviewFactory.create(
                session,
                bulkProductImportRun = dbRun,
                productsCreatedCount = computedOverview.productsCreatedCount!!,
                productsDraftCreatedCount = computedOverview.productsDraftCreatedCount!!,
                productsUpdatedCount = computedOverview.productsUpdatedCount!!,
                productsUnchangedCount = computedOverview.productsUnchangedCount!!,
                productsWithErrorsCount = computedOverview.productsWithErrorsCount!!,
                productsDeletedCount = computedOverview.productsDeletedCount!!,
                productsWithWarningsCount = computedOverview.productsWithWarningsCount!!,
                productsWithQualityIssuesCount = computedOverview.productsWithQualityIssuesCount!!,
                fileIsInvalid = computedOverview.fileIsInvalid!!,
            )
            // A retry can recompute the overview; only the first committed overview counts as a completion.
            val completion = if (dbRun.status == COMPLETE && existingOverview == null) {
                CompletedRunSnapshot(
                    runToken = dbRun.token,
                    brandToken = dbRun.brandToken,
                    uploadedImageCount = dbRun.uploadedImageCount,
                    outcome = CompletedImportRunOutcome(
                        importType = dbRun.type,
                        mode = dbRun.resolvedMode,
                        linesheetType = dbRun.linesheetType,
                        overview = computedOverview,
                    ),
                )
            } else {
                null
            }
            JobRun.done() to completion
        }
        if (completedRunOutcome != null) {
            val outcome = completedRunOutcome.outcome
            BulkProductImportRunOutcomeRecorder.recordOutcome(outcome)
            bulkProductUploadPeteRecorder.recordImportRunCompleted(
                brandToken = completedRunOutcome.brandToken,
                runToken = completedRunOutcome.runToken,
                linesheetType = outcome.linesheetType,
                importType = outcome.importType,
                mode = outcome.mode,
                overview = outcome.overview,
                uploadedImageCount = completedRunOutcome.uploadedImageCount,
                llmXpEnabled = llmBulkUploadAndActionsExperiment.isEnabled(completedRunOutcome.brandToken),
            )
        }
        return jobRun
    }
}
