package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BrandBulkProductsImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLogTable
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverviewTable
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_BULK_UPLOAD_REPORT_POPUP_BANNER_DISMISSED
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_BULK_UPLOAD_STATUS_SNACK_BAR_DISMISSED
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.ResetBrandMilestoneCountRequest
import com.faire.users.internal_service.SetBrandMilestoneRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.http.HttpStatus

private const val IMPORT_RUN_LOGS_BATCH_SIZE = 100
private const val IMPORT_RUN_ALREADY_IMPORTED_MESSAGE = "Import run has already been imported"
private const val IMPORT_RUN_BEING_PREPARED_MESSAGE = "This import run is still being prepared"
private const val IMPORT_RUN_FILE_NOT_UPLOADED_MESSAGE = "The file for this import run has not been uploaded yet"

private val UPLOAD_ENTRY_POINT_MILESTONES = listOf(
    BRAND_BULK_UPLOAD_STATUS_SNACK_BAR_DISMISSED,
    BRAND_BULK_UPLOAD_REPORT_POPUP_BANNER_DISMISSED,
)

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

private data class SubmittedRun(
    val batchOperationToken: Token<BATCH_OPERATION>,
    val submittedByUserToken: Token<USER>,
    val isCommittedBulkUpload: Boolean,
)

@Singleton
internal class BulkProductImportRunSubmitter @Inject constructor(
    private val transactor: Transactor,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val jobPublisher: JobPublisher,
    private val sessionDataProvider: SessionDataProvider,
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
) {
    /**
     * Starts an import pass only for a [PENDING] Faire linesheet whose file has been uploaded. A repeat submit
     * cannot start another pass unless the run is pending again. The mapper submits platform exports so their
     * photos can be attached before import.
     */
    fun submit(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
        mode: Mode?,
    ) {
        val sessionData = sessionDataProvider.get()
        val submittedByUserToken = currentSubmitterUserToken(sessionData)
        val productCreationSource = currentSubmitterCreationSource(sessionData)
        submitReadyImportRun(importRunToken, brandToken, mode, submittedByUserToken, productCreationSource)
    }

    /**
     * The user a submit in this request is attributed to: the admin impersonating the brand user, or else the brand
     * user. Null outside a user session, where the import falls back to the run's own user.
     */
    private fun currentSubmitterUserToken(sessionData: SessionData?): Token<USER>? {
        return sessionData?.impersonatorToken ?: sessionData?.userToken
    }

    private fun submitReadyImportRun(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
        mode: Mode?,
        submittedByUserToken: Token<USER>?,
        productCreationSource: ProductCreationSource?,
    ) {
        val (linesheetType, documentId) = transactor.callPrimaryReadOnly { session ->
            val dbBulkProductImportRun = findSubmittableImportRun(session, importRunToken, brandToken)
            dbBulkProductImportRun.linesheetType to dbBulkProductImportRun.documentId
        }
        requireImportRunFileReady(importRunToken, linesheetType, documentId)

        // The run can change while the file is checked outside the transaction.
        val submittedRun = transactor.callPrimary { session ->
            markImportRunSubmitted(session, findSubmittableImportRun(session, importRunToken, brandToken), mode)
        }

        publishImportJob(brandToken, submittedRun, submittedByUserToken, productCreationSource)
    }

    private fun markImportRunSubmitted(
        session: WriteSession,
        dbBulkProductImportRun: DbCatalogsBulkProductImportRun,
        mode: Mode?,
    ): SubmittedRun {
        prepareImportRunForNewPass(session, dbBulkProductImportRun, mode)

        dbBulkProductImportRun.status = SUBMITTED
        session.update(dbBulkProductImportRun)

        val dbBatchOperation = BatchOperationQueries.findByToken(session, dbBulkProductImportRun.batchOperationToken!!)
        return SubmittedRun(
            batchOperationToken = dbBatchOperation.token,
            submittedByUserToken = dbBatchOperation.userToken,
            isCommittedBulkUpload = dbBulkProductImportRun.type == BULK_UPLOADER
                && dbBulkProductImportRun.mode != DRY_RUN,
        )
    }

    private fun publishImportJob(
        brandToken: Token<BRAND>,
        submittedRun: SubmittedRun,
        submittedByUserToken: Token<USER>?,
        productCreationSource: ProductCreationSource?,
    ) {
        val brandOwnerLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)

        jobPublisher.publish(
            BrandBulkProductsImportJob(
                batchOperationToken = submittedRun.batchOperationToken,
                localeKey = brandOwnerLocaleKey,
                submittedByUserToken = submittedByUserToken ?: submittedRun.submittedByUserToken,
                brandToken = brandToken,
                productCreationSource = productCreationSource,
            ),
        )

        if (submittedRun.isCommittedBulkUpload) {
            resetUploadEntryPointMilestones(brandToken)
        }
    }

    /**
     * The creation source of the products imported for the brand user of this session, or null outside a user
     * session, as in a mapper job. A run's mapper job carries the value from the run's creation, so a run that the
     * mapper submits itself is attributed to the brand user who uploaded it.
     */
    fun currentSubmitterCreationSource(sessionData: SessionData?): ProductCreationSource? {
        sessionData?.userToken ?: return null
        return productCreationSourceTracker.getSourceForCurrentUserWith(BRAND_PORTAL_MULTIPLE_PRODUCTS)
    }

    private fun resetUploadEntryPointMilestones(brandToken: Token<BRAND>) {
        for (milestone in UPLOAD_ENTRY_POINT_MILESTONES) {
            val setResult = internalMilestoneServiceApi.setBrandMilestones(
                SetBrandMilestoneRequest(
                    brandMilestones = listOf(
                        SetBrandMilestoneRequest.BrandMilestonePair(
                            brandToken = brandToken.id,
                            brandMilestone = milestone,
                        ),
                    ),
                ),
            ).safeExecute()
            if (!setResult.succeededOrConflicted(brandToken, milestone)) return

            val resetResult = internalMilestoneServiceApi.resetBrandMilestoneCount(
                ResetBrandMilestoneCountRequest(
                    brandToken = brandToken.id,
                    brandMilestone = milestone,
                ),
            ).safeExecute()
            if (!resetResult.succeededOrConflicted(brandToken, milestone)) return
        }
    }

    private fun RetrofitResult<*, *>.succeededOrConflicted(
        brandToken: Token<BRAND>,
        milestone: BrandMilestone,
    ): Boolean {
        if (response?.code() == HttpStatus.SC_CONFLICT) {
            logger.warn("Upload entry point milestones were reset by a concurrent submit")
            return false
        }
        checkNotNull(success) { "Failed to update $milestone for brand $brandToken" }
        return true
    }

    private fun findSubmittableImportRun(
        session: ReadSession,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
    ): DbCatalogsBulkProductImportRun {
        val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
            session,
            importRunToken,
            brandToken,
        )

        when (dbBulkProductImportRun.status) {
            COMPLETE -> throw badRequest(
                message = IMPORT_RUN_ALREADY_IMPORTED_MESSAGE,
                entityToken = importRunToken,
            )
            PENDING -> Unit
            MAPPING, SUBMITTED, IN_PROGRESS -> throw badRequest(
                message = "Can not submit a bulk import run which is not $PENDING",
                entityToken = importRunToken,
            )
        }

        return dbBulkProductImportRun
    }

    private fun requireImportRunFileReady(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linesheetType: LinesheetConfigType,
        documentId: String,
    ) {
        if (linesheetType != LinesheetConfigType.FAIRE_LINESHEET) {
            throw badRequest(message = IMPORT_RUN_BEING_PREPARED_MESSAGE, entityToken = importRunToken)
        }

        if (!isImportRunFileSaved(documentId)) {
            throw badRequest(message = IMPORT_RUN_FILE_NOT_UPLOADED_MESSAGE, entityToken = importRunToken)
        }
    }

    private fun isImportRunFileSaved(documentId: String): Boolean {
        return documentId.isNotBlank() && brandBulkProductsFileStore.checkExistsInS3(documentId)
    }

    private fun prepareImportRunForNewPass(
        session: WriteSession,
        dbBulkProductImportRun: DbCatalogsBulkProductImportRun,
        mode: Mode?,
    ) {
        if (mode != null) {
            dbBulkProductImportRun.mode = mode
        }
        dbBulkProductImportRun.productsToProcessCount = null
        clearImportRunPassResults(session, dbBulkProductImportRun.id)

        val userToken = dbBulkProductImportRun.userToken
            ?: BatchOperationQueries.findByToken(session, dbBulkProductImportRun.batchOperationToken!!).userToken
        val dbBatchOperation = batchOperationFactory.create(session, userToken)
        dbBulkProductImportRun.batchOperationToken = dbBatchOperation.token
    }

    private fun clearImportRunPassResults(
        session: WriteSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
    ) {
        deletePaged(session) {
            session.createYawnCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
                val importRuns = join(logs.bulkProductImportRun)
                addEq(importRuns.id, importRunId)
            }.maxResults(IMPORT_RUN_LOGS_BATCH_SIZE).list()
        }

        deletePaged(session) {
            session.createYawnCriteria(DbCatalogsBulkProductImportRunOverviewTable) { overviews ->
                val importRuns = join(overviews.bulkProductImportRun)
                addEq(importRuns.id, importRunId)
            }.maxResults(IMPORT_RUN_LOGS_BATCH_SIZE).list()
        }
    }

    private fun <T : DbEntity> deletePaged(
        session: WriteSession,
        loadPage: () -> List<T>,
    ) {
        while (true) {
            val page = loadPage()
            if (page.isEmpty()) return
            for (entity in page) {
                session.delete(entity)
            }
            session.flush()
        }
    }
}
