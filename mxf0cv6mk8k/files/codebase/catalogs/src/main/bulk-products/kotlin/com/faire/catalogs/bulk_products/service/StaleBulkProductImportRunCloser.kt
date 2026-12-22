package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.catalogs.bulk_products.OrderProductsJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.DeadLetteredChunkErrorResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.time.Clock
import com.faire.external.BatchOperationItemQueries
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val LOST_CHUNK_MESSAGE = "Chunk lost; closed by the stale-run sweeper"
private const val BEFORE_CHUNKING_MESSAGE = "Upload stopped before its products were processed"

internal enum class StaleRunCloseOutcome {
    CLOSED_WITH_LOST_CHUNKS,
    COMPLETED_ONLY,
    FAILED_BEFORE_CHUNKING,
    SKIPPED,
}

/**
 * Recovers stale runs for brands owned by catalogs. Each lost item gets one product-group error
 * without spreadsheet row attribution. The final primary read rechecks the prepared pass before completion.
 * Enable sweeping only once every pod can read unnumbered product errors and rollback is no longer expected.
 */
@Singleton
internal class StaleBulkProductImportRunCloser @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val bulkProductsServiceSourceChecker: BulkProductsServiceSourceChecker,
    private val transitioner: BulkProductImportStateTransitioner,
    private val importRunLogFactory: DbBulkProductImportRunLogFactory,
    private val stringTranslator: StringTranslator,
    private val jobPublisher: JobPublisher,
) {
    fun close(importRunId: Id<DbCatalogsBulkProductImportRun>, staleBefore: DateTime): StaleRunCloseOutcome {
        val preparedRun = transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByIdOrNull(session, importRunId) ?: return@callPrimary null
            if (!bulkProductsServiceSourceChecker.isSourceForBrand(dbRun.brandToken)) return@callPrimary null
            val batchToken = dbRun.batchOperationToken ?: return@callPrimary null
            if (!isOpen(dbRun.status) || !dbRun.updatedAt.isBefore(staleBefore)) return@callPrimary null

            val latestProgress = BatchOperationItemQueries.latestCompletedAtByOperationToken(
                session,
                batchToken,
                excludingErrorMessage = LOST_CHUNK_MESSAGE,
            )
            if (latestProgress != null && !latestProgress.isBefore(staleBefore)) return@callPrimary null

            val dbPendingItems = BatchOperationItemQueries.findPendingItemsByOperationToken(session, batchToken)
            if (dbPendingItems.isEmpty()) {
                val hasCompletedItems = latestProgress != null ||
                    BatchOperationItemQueries.countCompletedItemsByOperationToken(session, batchToken) > 0
                val outcome = if (hasCompletedItems) {
                    StaleRunCloseOutcome.COMPLETED_ONLY
                } else {
                    StaleRunCloseOutcome.FAILED_BEFORE_CHUNKING
                }
                return@callPrimary PreparedRun(batchToken, outcome)
            }

            val error = DeadLetteredChunkErrorResolver.buildChunkError(
                stringTranslator = stringTranslator,
                localeKey = LocaleKey.ENGLISH,
                localizationKey = "xlsx_bulk_uploader.error.stale_chunk",
            )
            for (dbItem in dbPendingItems) {
                dbItem.fail(clock, LOST_CHUNK_MESSAGE)
                importRunLogFactory.createLostProductGroupErrorLog(session, dbRun.token, dbItem.id, error)
            }
            PreparedRun(batchToken, StaleRunCloseOutcome.CLOSED_WITH_LOST_CHUNKS)
        } ?: return StaleRunCloseOutcome.SKIPPED

        val isSameOpenPass = transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByIdOrNull(session, importRunId)
                ?: return@callPrimaryReadOnly false
            isOpen(dbRun.status) && dbRun.batchOperationToken == preparedRun.batchToken
        }
        if (!isSameOpenPass) return StaleRunCloseOutcome.SKIPPED

        if (preparedRun.outcome == StaleRunCloseOutcome.FAILED_BEFORE_CHUNKING) {
            val transitioned = transitioner.markImportRunAsFailure(preparedRun.batchToken, BEFORE_CHUNKING_MESSAGE)
            if (!transitioned) return StaleRunCloseOutcome.SKIPPED
        } else {
            val status = transitioner.markImportRunAsSuccess(importRunId, preparedRun.batchToken)
                ?: return StaleRunCloseOutcome.SKIPPED
            if (status == COMPLETE) jobPublisher.publish(OrderProductsJob(importRunId))
        }
        return preparedRun.outcome
    }

    private fun isOpen(status: ImportStatus): Boolean = status == SUBMITTED || status == IN_PROGRESS

    private data class PreparedRun(
        val batchToken: Token<BATCH_OPERATION>,
        val outcome: StaleRunCloseOutcome,
    )
}
