package com.faire.catalogs.bulk_products.service

import com.faire.brand.InternalBrandStateClient
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.bulk_products.CreateBulkProductImportRunOverviewJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkImportRunLifecycle
import com.faire.catalogs.bulk_products.service.BulkProductImportPassMetricsRecorder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.common.getTimestamp
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.email.proto.EmailData
import com.faire.external.BatchOperationItemQueries
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.external.DbBatchOperationItem
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.admin.AdminComment
import com.faire.proto.data.BatchOperationUpdated
import com.faire.proto.data.BatchOperationUpdated.State.COMPLETED
import com.faire.proto.data.BatchOperationUpdated.State.ERROR
import com.faire.proto.data.Brand
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.rfc3339.Timestamp
import com.faire.proto.websockets.NexusWebSocketDispatchRequest
import com.faire.proto.websockets.WebSocketMessage
import com.faire.users.AdminUserCommentCreator
import com.faire.users.AdminUserCommentCreator.CommentCreator
import com.faire.users.InternalUserIdentityClient
import com.faire.webserver.websocket.ConnectedClientsRouter
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class BulkProductImportStateTransitioner @Inject constructor(
    private val connectedClientsRouter: ConnectedClientsRouter,
    private val internalBulkImportExportEmailClient: InternalBulkImportExportEmailClient,
    private val transactor: Transactor,
    private val clock: Clock,
    private val dbBatchOperationItemFactory: DbBatchOperationItem.Factory,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val jobPublisher: JobPublisher,
    private val adminUserCommentCreator: AdminUserCommentCreator,
    private val internalUserIdentityClient: InternalUserIdentityClient,
    private val brandBulkProductService: BrandBulkProductService,
    private val internalBrandStateClient: InternalBrandStateClient,
    private val bulkProductImportPassMetricsRecorder: BulkProductImportPassMetricsRecorder,
) {
    fun jobCompleted(
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkMetadata: ChunkMetadata,
        isDeadLettered: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbBatchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session,
                batchOperationToken = batchOperationToken,
                itemToken = chunkMetadata.getKeyForBatchOperationItem(),
            )

            if (isDeadLettered) {
                dbBatchOperationItem.fail(clock, "Job retry limit exceeded")
            } else {
                val brandProductsUrl = urlFactoryBuilderProvider.get().build(true).brandProducts()
                dbBatchOperationItem.complete(clock, brandProductsUrl)
            }
            // Skip session.update(dbBatchOperationItem) to avoid OptimisticLockExceptions
            // For imports with many DbBatchOperationItems, updating will lead to contention on the parent DbBatchOperation
        }
    }

    /**
     * Skips a run read as COMPLETE before taking its row lock. If another worker completes it
     * after the read, the lock's version check rejects the stale entity and the transaction
     * retries, so the pre-lock check sees COMPLETE.
     * Returns null if another worker already closed the run or the batch no longer matches.
     */
    fun markImportRunAsSuccess(
        bulkProductImportRunId: Id<DbCatalogsBulkProductImportRun>,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): ImportStatus? {
        val run = transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findById(
                session,
                bulkProductImportRunId,
            )
            if (dbBulkProductImportRun.batchOperationToken != batchOperationToken) {
                return@callPrimary null
            }
            if (skipIfComplete(dbBulkProductImportRun.status, dbBulkProductImportRun.token)) {
                return@callPrimary null
            }
            session.lockForUpdate(dbBulkProductImportRun)
            val returnsToPending = BulkImportRunLifecycle.isRevalidatableBulkUploaderDryRun(
                dbBulkProductImportRun.type,
                dbBulkProductImportRun.resolvedMode,
            )
            dbBulkProductImportRun.status = if (returnsToPending) PENDING else COMPLETE
            session.update(dbBulkProductImportRun)

            val dbBatchOperation = BatchOperationQueries.findByToken(session, batchOperationToken)
            dbBatchOperation.updatedAt = clock.currentDateTime()

            if (dbBatchOperation.items.isEmpty()) {
                val brandProductsUrl = urlFactoryBuilderProvider.get().build(true).brandProducts()
                val documentId = dbBulkProductImportRun.documentId
                dbBatchOperation.items.add(dbBatchOperationItemFactory.create(session, dbBatchOperation, documentId))
                dbBatchOperation.items.single().complete(clock, brandProductsUrl)
            }
            session.update(dbBatchOperation)

            CompletedImportRunSummary(dbBulkProductImportRun, dbBatchOperation, returnsToPending)
        } ?: return null

        if (!run.returnsToPending) {
            val runOverview = runOverview(run)

            val hasIssues = runOverview.fileIsInvalid == true || ((runOverview.productsWithErrorsCount) ?: 0L) > 0L
            if (hasIssues) {
                internalBrandStateClient.compareAndSetBrandState(
                    brandToken = run.brandToken,
                    expectedState = Brand.State.SELF_SERVE_PRODUCT_UPLOAD,
                    newState = Brand.State.ASSISTED_UPLOAD_PENDING,
                )
            }
            maybeSendUploadCompleteEmail(run, runOverview)

            if (
                run.type != BulkProductImportRun.ImportType.VALIDATION_ONLY &&
                internalUserIdentityClient.getEmployeeStatus(run.userToken) == true
            ) {
                buildAdminBulkProductImportSuccessComment(
                    brandToken = run.brandToken,
                    comment = "Bulk upload succeeded, uploaded ${run.productsToProcessCount} products",
                )
            }
        }

        jobPublisher.delayedPublish(
            job = CreateBulkProductImportRunOverviewJob(
                importRunId = bulkProductImportRunId,
                batchOperationToken = batchOperationToken,
            ),
            publishAt = clock.currentDateTime().plusSeconds(IMPORT_RUN_OVERVIEW_JOB_DELAY_SECONDS),
        )

        dispatchWebSocketMessage(
            batchOperationUpdated = BatchOperationUpdated(batchToken = batchOperationToken.id, state = COMPLETED),
            userToken = run.userToken,
        )

        bulkProductImportPassMetricsRecorder.recordSuccessfulPass(bulkProductImportRunId, batchOperationToken)
        return run.status
    }

    /**
     * Skips a run read as COMPLETE before taking its row lock. If another worker completes it
     * after the read, the lock's version check rejects the stale entity and the transaction
     * retries, so the pre-lock check sees COMPLETE.
     * Returns false if another worker already closed the run or no run matches the batch.
     */
    fun markImportRunAsFailure(batchOperationToken: Token<BATCH_OPERATION>, errorMessage: String?): Boolean {
        val run = transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.singleByBatchOperationTokenOrNull(
                session = session,
                batchToken = batchOperationToken,
            ) ?: return@callPrimary null

            if (skipIfComplete(dbBulkProductImportRun.status, dbBulkProductImportRun.token)) {
                return@callPrimary null
            }
            session.lockForUpdate(dbBulkProductImportRun)
            val returnsToPending = BulkImportRunLifecycle.isRevalidatableBulkUploaderDryRun(
                dbBulkProductImportRun.type,
                dbBulkProductImportRun.resolvedMode,
            )
            dbBulkProductImportRun.status = if (returnsToPending) PENDING else COMPLETE
            session.update(dbBulkProductImportRun)

            val dbBatchOperation = BatchOperationQueries.findByToken(session, dbBulkProductImportRun.batchOperationToken!!)
            val documentId = dbBulkProductImportRun.documentId

            val dbBatchOperationItem = dbBatchOperationItemFactory.create(session, dbBatchOperation, documentId)
            dbBatchOperation.items.add(dbBatchOperationItem)
            dbBatchOperationItem.fail(clock, errorMessage ?: "Job retry limit exceeded")
            session.update(dbBatchOperation)

            CompletedImportRunSummary(dbBulkProductImportRun, dbBatchOperation, returnsToPending)
        } ?: return false

        if (!run.returnsToPending && run.sendsUploadCompleteEmail) {
            maybeSendUploadCompleteEmail(run, runOverview(run))
        }

        jobPublisher.delayedPublish(
            job = CreateBulkProductImportRunOverviewJob(
                importRunId = run.runId,
                batchOperationToken = batchOperationToken,
            ),
            publishAt = clock.currentDateTime().plusSeconds(IMPORT_RUN_OVERVIEW_JOB_DELAY_SECONDS),
        )

        dispatchWebSocketMessage(
            batchOperationUpdated = BatchOperationUpdated(batchToken = batchOperationToken.id, state = ERROR),
            userToken = run.userToken,
        )

        bulkProductImportPassMetricsRecorder.recordFailedPass(run.runId, batchOperationToken)
        return true
    }

    private fun skipIfComplete(status: ImportStatus, runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Boolean {
        if (status != COMPLETE) return false
        logger.info(
            "Skipping completion for an already complete bulk import run",
            CustomLogDetails.metadata("runToken" to runToken.id),
        )
        return true
    }

    private fun dispatchWebSocketMessage(batchOperationUpdated: BatchOperationUpdated, userToken: Token<USER>) {
        connectedClientsRouter.dispatchMessage(
            app = NexusWebSocketDispatchRequest.WebSocketApplication.BATCH_OPERATION,
            userToken = userToken,
            message = WebSocketMessage(
                type = WebSocketMessage.Type.BATCH_OPERATION_UPDATED,
                batchOperationUpdated = batchOperationUpdated,
            ),
        )
    }

    private fun runOverview(run: CompletedImportRunSummary): BulkProductImportRunOverview {
        return brandBulkProductService.getBulkProductImportRunDetails(
            brandToken = run.brandToken,
            bulkProductImportRunToken = run.runToken,
        ).runOverview!!
    }

    private fun maybeSendUploadCompleteEmail(run: CompletedImportRunSummary, runOverview: BulkProductImportRunOverview) {
        if (!run.sendsUploadCompleteEmail) return

        internalBulkImportExportEmailClient.sendBulkUploadCompleteEmail(
            EmailData.BrandBulkUploadComplete(
                bulkProductImportRunToken = run.runToken.id,
                brandToken = run.brandToken.id,
                userToken = run.userToken.id,
                submittedAt = run.submittedAt,
                fileIsInvalid = runOverview.fileIsInvalid == true,
                productsCreatedCount = runOverview.productsCreatedCount ?: 0L,
                productsDraftCreatedCount = runOverview.productsDraftCreatedCount ?: 0L,
                productsUpdatedCount = runOverview.productsUpdatedCount ?: 0L,
                productsDeletedCount = runOverview.productsDeletedCount ?: 0L,
                productsWithErrorsCount = runOverview.productsWithErrorsCount ?: 0L,
            ),
        )
    }

    private fun buildAdminBulkProductImportSuccessComment(
        brandToken: Token<BRAND>,
        comment: String,
    ) {
        adminUserCommentCreator.addComment(
            commentCreator = CommentCreator.RobotUser,
            brandToken = brandToken,
            comment = comment,
            reason = AdminComment.Reason.BULK_PRODUCT_UPLOAD,
            actionDescription = "Bulk Upload Product XLSX for Brand",
        )
    }

    private data class CompletedImportRunSummary(
        val runId: Id<DbCatalogsBulkProductImportRun>,
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        val brandToken: Token<BRAND>,
        val userToken: Token<USER>,
        val type: BulkProductImportRun.ImportType,
        val resolvedMode: BulkProductImportRun.Mode,
        val submittedAt: Timestamp,
        val returnsToPending: Boolean,
        val status: ImportStatus?,
        val productsToProcessCount: Long?,
    ) {
        val sendsUploadCompleteEmail: Boolean
            get() = type == BulkProductImportRun.ImportType.BULK_UPLOADER && resolvedMode == COMMIT

        constructor(
            dbBulkProductImportRun: DbCatalogsBulkProductImportRun,
            dbBatchOperation: DbBatchOperation,
            returnsToPending: Boolean,
        ) : this(
            runId = dbBulkProductImportRun.id,
            runToken = dbBulkProductImportRun.token,
            brandToken = dbBulkProductImportRun.brandToken,
            userToken = dbBatchOperation.userToken,
            type = dbBulkProductImportRun.type,
            resolvedMode = dbBulkProductImportRun.resolvedMode,
            submittedAt = dbBulkProductImportRun.createdAt.getTimestamp(),
            returnsToPending = returnsToPending,
            status = dbBulkProductImportRun.status,
            productsToProcessCount = dbBulkProductImportRun.productsToProcessCount,
        )
    }

    companion object {
        // Delay in case that replica table is not updated
        const val IMPORT_RUN_OVERVIEW_JOB_DELAY_SECONDS: Int = 1
    }
}
