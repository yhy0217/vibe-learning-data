package com.faire.catalogs.bulk_products.mapper.jobs

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BrandBulkProductsImportJob
import com.faire.catalogs.bulk_products.BulkProductUploadPeteRecorder
import com.faire.catalogs.bulk_products.ImportRunClassifier
import com.faire.catalogs.bulk_products.LinesheetMapperFailureRecorder
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploadFolderListing
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.images.PhotoUploadsCopier
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMappingOutcome
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer
import java.time.Duration
import java.time.Instant

private const val ERROR_MESSAGE_TRANSLATION_KEY = "xlsx_bulk_uploader.error.error_reading_file"
private const val N41_ERROR_MESSAGE_TRANSLATION_KEY = "xlsx_bulk_uploader.error.n41_file_not_read"
private const val COPY_SUMMARY_MESSAGE = "Copied photo uploads into the import run"

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Keeps the status a run was found in when the mapper job did not submit it, because a run another delivery already
 * submitted must be told apart from one that was never submitted.
 */
private sealed interface ImportRunSubmitResult {
    data object Submitted : ImportRunSubmitResult

    data class NotSubmitted(val foundStatus: BulkProductImportRun.ImportStatus) : ImportRunSubmitResult
}

private data class RunPhotoCopyCounts(val copied: Int = 0, val failed: Int = 0, val leftOut: Int = 0)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class LinesheetMapperExecutionJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val stringTranslator: StringTranslator,
    private val sheetLoggerFactory: SheetLogger.Factory,
    private val linesheetMapperService: LinesheetMapperService,
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val photoUploadsCopier: PhotoUploadsCopier,
    private val clock: Clock,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
) : JobHandler<LinesheetMapperExecutionJobHandler.Job> {
    override fun handle(job: Job): JobRun {
        val handleStartedAt = clock.currentInstant()
        if (!setImportRunStatusToMapping(job.importRunToken)) {
            return JobRun.skip("Import run status is not PENDING")
        }

        val (brandName, brandShopCurrency) = transactor.callReplicaReadOnly { session ->
            val brand = BrandQueries.findByToken(session, job.brandToken)
            brand.name to brand.shopCurrency
        }

        val locale = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(job.brandToken)
        val outcome = linesheetMapperService.mapLinesheetWithOutcome(
            locale = locale,
            brandName = brandName,
            brandToken = job.brandToken,
            documentToken = job.documentToken,
            configType = job.classificationType,
            brandShopCurrency = brandShopCurrency,
        )

        if (outcome is LinesheetMappingOutcome.Failed) {
            logger.warn(
                "Failed to map linesheet",
                LinesheetMapperFailureRecorder.failureMetadata(
                    linesheetType = job.classificationType,
                    brandToken = job.brandToken,
                    documentToken = job.documentToken,
                    importRunToken = job.importRunToken,
                ),
            )
            failImportRun(
                locale = locale,
                importRunToken = job.importRunToken,
                errorMessageKey = unreadableFileErrorKey(job),
            )
            recordMappingError(job, outcome.reason)
            return JobRun.done()
        }

        val sheets = (outcome as LinesheetMappingOutcome.Mapped).sheets
        val buffer = Buffer()
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(sheets, buffer.outputStream())

        brandBulkProductsFileStore.saveToS3(job.documentId, buffer.inputStream())

        val photoCounts = copyPhotoUploadsToRun(job, handleStartedAt)

        val submitResult = submitImportRun(job, locale, photoCounts.copied)
        if (submitResult is ImportRunSubmitResult.NotSubmitted) {
            onImportRunNotSubmitted(job = job, locale = locale, foundStatus = submitResult.foundStatus)
        } else {
            bulkProductUploadPeteRecorder.recordImportRunMappingSuccess(
                brandToken = job.brandToken,
                runToken = job.importRunToken,
                linesheetType = job.classificationType,
                photosCopiedCount = photoCounts.copied,
                photosFailedCount = photoCounts.failed,
                photosLeftOutCount = photoCounts.leftOut,
                llmXpEnabled = llmBulkUploadAndActionsExperiment.isEnabled(job.brandToken),
            )
        }

        return JobRun.done()
    }

    /**
     * Copies the photos of the job's upload folders into the run and returns [RunPhotoCopyCounts].
     * Timed-out copies count as failures, separate from photos excluded by caps.
     *
     * It runs before the submit because the import caches the run's photo list in Redis for 12 hours on its first
     * read, so a photo copied after the import started would never be used. The deadline is the earlier of
     * [PhotoUploads.COPY_TIME_BUDGET] after the copy starts and [PhotoUploads.COPY_DEADLINE_AFTER_JOB_START] after
     * [handleStartedAt], because the consumer extends the job's SQS lease only until the 3,600 s execution timeout, and
     * mapping, copy and submit must all finish before it whatever the mapping took. A listing error is not caught: it
     * fails the attempt, and the retry lists the folders again.
     */
    private fun copyPhotoUploadsToRun(job: Job, handleStartedAt: Instant): RunPhotoCopyCounts {
        if (job.photoUploadDocumentTokens.isEmpty()) return RunPhotoCopyCounts()

        val copyStartedAt = clock.currentInstant()
        val folders = job.photoUploadDocumentTokens.take(PhotoUploads.MAX_FOLDERS_PER_RUN).map { documentToken ->
            PhotoUploadFolderListing(
                documentToken = documentToken,
                names = brandBulkProductImageFileStore.listPhotoUploads(job.brandToken, documentToken).map { it.name },
            )
        }
        val selection = PhotoUploads.selectPhotosToCopy(folders)
        val foldersLeftOut = job.photoUploadDocumentTokens.size - folders.size
        val deadline = minOf(
            copyStartedAt + PhotoUploads.COPY_TIME_BUDGET,
            handleStartedAt + PhotoUploads.COPY_DEADLINE_AFTER_JOB_START,
        )
        val counts = photoUploadsCopier.copyAll(selection.photos, deadline) { (documentToken, name) ->
            brandBulkProductImageFileStore.copyPhotoUploadToRun(
                brandToken = job.brandToken,
                documentToken = documentToken,
                name = name,
                bulkProductImportRunToken = job.importRunToken,
            )
        }

        val summary = CustomLogDetails.metadata(
            "bulk-product-import-run-token" to job.importRunToken.id,
            "photo-upload-document-tokens" to job.photoUploadDocumentTokens.joinToString { it.id },
            "photo-uploads-copied" to counts.copied,
            "photo-uploads-failed" to counts.failed,
            "photo-uploads-skipped-for-time" to counts.skippedForTime,
            "photo-uploads-left-out-over-caps" to selection.leftOutOverCaps,
            "photo-upload-folders-left-out-over-cap" to foldersLeftOut,
            "photo-uploads-copy-elapsed-ms" to Duration.between(copyStartedAt, clock.currentInstant()).toMillis(),
        ) + (LogMetadataKeys.BRAND_TOKEN to job.brandToken.id)
        if (counts.failed > 0) {
            logger.warn(COPY_SUMMARY_MESSAGE, summary, counts.firstFailure)
        } else {
            logger.info(COPY_SUMMARY_MESSAGE, summary)
        }
        return RunPhotoCopyCounts(
            copied = counts.copied,
            failed = counts.failed + counts.skippedForTime,
            leftOut = selection.leftOutOverCaps,
        )
    }

    /**
     * The redelivery guard lets a second delivery map a MAPPING run again, so two deliveries of one job can both reach
     * the submit. The one that loses finds the run submitted, importing or imported, and failing it then would either
     * stop the import before it starts or show an imported run as failed, so it is left as it is. Any other status
     * means no delivery submitted the run, which stays a failure.
     */
    private fun onImportRunNotSubmitted(job: Job, locale: LocaleKey, foundStatus: BulkProductImportRun.ImportStatus) {
        if (ImportRunClassifier.isLeftForAnotherMapperDelivery(foundStatus)) {
            LinesheetMapperFailureRecorder.warnLeftByAnotherDelivery(
                linesheetType = job.classificationType,
                brandToken = job.brandToken,
                documentToken = job.documentToken,
                importRunToken = job.importRunToken,
                status = foundStatus,
            )
            return
        }

        failImportRun(
            locale = locale,
            importRunToken = job.importRunToken,
        )
        recordFailure(LinesheetMapperFailureMetric.Reason.SUBMIT_FAILED, job, foundStatus)
        recordMappingError(job, LinesheetMapperFailureMetric.Reason.SUBMIT_FAILED)
    }

    override fun onDeadLettered(
        job: Job,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        recordFailure(LinesheetMapperFailureMetric.Reason.DEAD_LETTERED, job)
        val leftStatus = failImportRun(
            locale = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(job.brandToken),
            importRunToken = job.importRunToken,
            leaveRunSubmittedByAnotherDelivery = true,
            errorMessageKey = unreadableFileErrorKey(job),
        )
        if (leftStatus != null) {
            LinesheetMapperFailureRecorder.warnLeftByAnotherDelivery(
                linesheetType = job.classificationType,
                brandToken = job.brandToken,
                documentToken = job.documentToken,
                importRunToken = job.importRunToken,
                status = leftStatus,
            )
        } else {
            recordMappingError(job, LinesheetMapperFailureMetric.Reason.DEAD_LETTERED)
        }

        return defaultMetricTags
    }

    private fun recordFailure(
        reason: LinesheetMapperFailureMetric.Reason,
        job: Job,
        importRunStatus: BulkProductImportRun.ImportStatus? = null,
    ) {
        LinesheetMapperFailureRecorder.record(
            reason = reason,
            linesheetType = job.classificationType,
            brandToken = job.brandToken,
            documentToken = job.documentToken,
            importRunToken = job.importRunToken,
            importRunStatus = importRunStatus,
        )
    }

    private fun recordMappingError(job: Job, reason: LinesheetMapperFailureMetric.Reason) {
        bulkProductUploadPeteRecorder.recordImportRunMappingError(
            brandToken = job.brandToken,
            runToken = job.importRunToken,
            linesheetType = job.classificationType,
            reason = reason,
            llmXpEnabled = llmBulkUploadAndActionsExperiment.isEnabled(job.brandToken),
        )
    }

    private fun setImportRunStatusToMapping(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): Boolean {
        return transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findByTokenForUpdate(
                session = session,
                token = importRunToken,
            )
            when (ImportRunMappingTransitionResolver.resolve(dbBulkProductImportRun.status)) {
                ImportRunMappingTransition.RETRY_MAPPING -> true
                ImportRunMappingTransition.REJECT -> false
                ImportRunMappingTransition.START_MAPPING -> {
                    dbBulkProductImportRun.status = BulkProductImportRun.ImportStatus.MAPPING
                    session.update(dbBulkProductImportRun)
                    true
                }
            }
        }
    }

    private fun unreadableFileErrorKey(job: Job): String {
        return if (
            job.classificationType == LinesheetConfigType.N41_LINESHEET &&
            llmBulkUploadAndActionsExperiment.isEnabled(job.brandToken)
        ) {
            N41_ERROR_MESSAGE_TRANSLATION_KEY
        } else {
            ERROR_MESSAGE_TRANSLATION_KEY
        }
    }

    /**
     * @param leaveRunSubmittedByAnotherDelivery Leaves a run that another delivery of the job already submitted, as
     *   [ImportRunClassifier.isLeftForAnotherMapperDelivery] decides. A dead-lettered job sets it because its timed-out
     *   attempts may still be running and one of them may have submitted the run. The status is read under the same
     *   row lock as the write, so no delivery can submit the run between the check and the failure.
     * @return The status the run was left in, or null when the run was failed.
     */
    private fun failImportRun(
        locale: LocaleKey,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        leaveRunSubmittedByAnotherDelivery: Boolean = false,
        errorMessageKey: String = ERROR_MESSAGE_TRANSLATION_KEY,
    ): BulkProductImportRun.ImportStatus? {
        return transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findByTokenForUpdate(
                session = session,
                token = importRunToken,
            )
            val status = dbBulkProductImportRun.status
            if (leaveRunSubmittedByAnotherDelivery && ImportRunClassifier.isLeftForAnotherMapperDelivery(status)) {
                return@callPrimary status
            }

            val sheetLogger = sheetLoggerFactory.create(dbBulkProductImportRun.token, bufferRowNotes = false)
            sheetLogger.logFileError(
                BulkImportError(
                    englishMessage = stringTranslator.get(
                        localeKey = LocaleKey.ENGLISH,
                        key = errorMessageKey,
                    ),
                    localizedMessage = stringTranslator.get(
                        localeKey = locale,
                        key = errorMessageKey,
                    ),
                    key = errorMessageKey,
                    code = BulkImportIssueCodeInfo.codeForKey(errorMessageKey),
                ),
            )

            dbBulkProductImportRun.status = BulkProductImportRun.ImportStatus.COMPLETE
            session.update(dbBulkProductImportRun)
            null
        }
    }

    /**
     * The import job is published in the transaction that writes SUBMITTED, so the run is never left SUBMITTED
     * without an import queued: a delivery that dies before the commit leaves it MAPPING, and a failed publish rolls
     * the status back. Other deliveries and dead-lettering leave a SUBMITTED run alone, so nothing else would fail it.
     * A run without a batch operation cannot be imported, so it is reported as not submitted with its MAPPING status,
     * which keeps it on the path that fails the run.
     *
     * @param copiedPhotoCount Added to the run's photo count rather than set, so photos uploaded to the run itself
     *   stay counted. It is added only with the SUBMITTED write, so a losing delivery that finds the run already
     *   submitted adds nothing and the photos it copied again are not counted twice.
     */
    private fun submitImportRun(job: Job, locale: LocaleKey, copiedPhotoCount: Int): ImportRunSubmitResult {
        return transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findByTokenForUpdate(
                session = session,
                token = job.importRunToken,
            )

            val batchOperationToken = dbBulkProductImportRun.batchOperationToken
            if (dbBulkProductImportRun.status != BulkProductImportRun.ImportStatus.MAPPING || batchOperationToken == null) {
                return@callPrimary ImportRunSubmitResult.NotSubmitted(foundStatus = dbBulkProductImportRun.status)
            }

            dbBulkProductImportRun.status = BulkProductImportRun.ImportStatus.SUBMITTED
            dbBulkProductImportRun.uploadedImageCount += copiedPhotoCount
            session.update(dbBulkProductImportRun)
            jobPublisher.publish(
                BrandBulkProductsImportJob(
                    submittedByUserToken = job.userToken,
                    brandToken = job.brandToken,
                    batchOperationToken = batchOperationToken,
                    localeKey = locale,
                    productCreationSource = job.productCreationSource,
                ),
            )

            ImportRunSubmitResult.Submitted
        }
    }

    /**
     * The queued request to turn a source linesheet into an importable run. Older payloads can include
     * retired fields because queued jobs can outlive a deployment.
     *
     * @property photoUploadDocumentTokens The documents whose photo-uploads folders the mapper copies into the run
     *   before submitting it. It is non-null with a default because the job payload goes through the Gson adapter that
     *   builds the job with `callBy`: a job published before the field existed then gets an empty list, while a
     *   nullable parameter would be preset to null and lose its default. [documentToken] cannot stand in: it is the
     *   run's own file, which is not always the document whose folder holds the photos, and one run can draw on
     *   several folders. Create may pass it only once both the monolith and the catalogs service run this field,
     *   because a worker without it skips the field and submits the run without its photos.
     */
    data class Job(
        val userToken: Token<USER>,
        val brandToken: Token<BRAND>,
        val documentId: String,
        val documentToken: Token<DOCUMENT>,
        val classificationType: LinesheetConfigType,
        val importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        val brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        val productCreationSource: ProductCreationSource?,
        val photoUploadDocumentTokens: List<Token<DOCUMENT>> = listOf(),
    ) : MqJob
}
