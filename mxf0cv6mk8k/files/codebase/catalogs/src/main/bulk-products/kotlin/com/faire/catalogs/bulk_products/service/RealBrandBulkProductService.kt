package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.api.requireRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.bulk_products.BrandBulkProductsImportJob
import com.faire.catalogs.bulk_products.BrandCatalogPartitionJob
import com.faire.catalogs.bulk_products.BulkProductUploadPeteRecorder
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.ImportRunClassifier
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverviewTable
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.mapper.jobs.LinesheetMapperExecutionJobHandler
import com.faire.catalogs.bulk_products.mapper.service.toLinesheetConfigType
import com.faire.catalogs.bulk_products.persistence.queries.BulkImportProductCatalogQueries
import com.faire.catalogs.bulk_products.persistence.queries.CreatedProductOutcomeLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.Companion.IMPORT_RUN_DISPLAY_DURATION_IN_DAYS
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Asynchronous
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Synchronous
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.XlsxStreamWriter
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.NAME_ASC
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.PRODUCT_ARRANGEMENT
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.documents.InternalDocumentClient
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BatchedProductImportRunRequest
import com.faire.proto.data.BatchedProductImportRunResponse.DocumentImportRun
import com.faire.proto.data.BulkProductClassifyDocumentsResponse
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.BulkProductImportRunOverview.LiveOutcomeCounts
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_TEMPLATE
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.RunLevelBulkProductImportRunLog
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.settings.Settings
import com.faire.users.InternalUserIdentityClient
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.io.InputStream
import java.net.URI

private const val IMPORT_RUN_LOGS_BATCH_SIZE = 100
private const val BULK_PRODUCT_IMPORT_RUN_TOKEN_SIZE = 25
private const val CANNOT_MODIFY_IMPORTED_RUN_MESSAGE = "Cannot modify an import run which has already been imported"
private const val CATALOG_TOO_LARGE_FOR_AUTOMATED_EXPORT_MESSAGE = "Catalog too large for automated export"
private const val WEIGHTS_AND_DIMS_EXPORT_UNSUPPORTED_MESSAGE = "Weights and dimensions exports are not supported"
private const val MAX_RUNS_WITH_LIVE_OUTCOME_COUNTS = 20
private const val LIVE_OUTCOME_LOG_PAGE_SIZE = 5_000
private const val MAX_LIVE_OUTCOME_PREVIEW_PRODUCTS = 3
private const val MAX_LIVE_OUTCOME_PREVIEW_CANDIDATES = 30
private const val LIVE_OUTCOME_PREVIEW_BATCH_SIZE = 10

private val NO_LIVE_OUTCOME_COUNTS = LiveOutcomeCounts(
    readyToPublishCount = 0L,
    missingFieldsCount = 0L,
    publishedCount = 0L,
)

private val DEPRECATED_IMPORT_TYPES = setOf(ImportType.ATTRIBUTE_UPLOADER)

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class RealBrandBulkProductService @Inject constructor(
    private val brandBulkProductExportSizeChecker: BrandBulkProductExportSizeChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val bulkProductsExportGenerator: BulkProductsExportGenerator,
    private val bulkProductsValidationOnlyTemplateGenerator: BulkProductsValidationOnlyTemplateGenerator,
    private val importRunFactory: DbCatalogsBulkProductImportRun.Factory,
    private val transactor: Transactor,
    private val batchOperationFactory: DbBatchOperation.Factory,
    private val jobPublisher: JobPublisher,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val settings: Settings,
    private val entityLevelBulkProductImportRunLogIteratorFactory: EntityLevelBulkProductImportRunLogIterator.Factory,
    private val shopPreferencesFetcher: ShopPreferencesFetcher,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val actionScopedManuallySetBrandTokenForBulkUpload:
    ActionScopedOptional<ManuallySetBrandTokenForBulkUpload>,
    private val documentClassifier: BulkUploaderDocumentClassifier,
    private val internalUserIdentityClient: InternalUserIdentityClient,
    private val internalDocumentClient: InternalDocumentClient,
    private val internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient,
    private val bulkProductImportRunSubmitter: BulkProductImportRunSubmitter,
    private val photoUploadsSaver: PhotoUploadsSaver,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
) : BrandBulkProductService {

    // For bulk product editing.
    override fun exportProducts(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        productExport: ProductExportRequest,
        columnFilters: ExportColumnFilters,
        allowAsync: Boolean,
    ): ProductExportResponse {
        actionScopedManuallySetBrandTokenForBulkUpload.getOrThrow().token = brandToken

        val exportFilters = ExportProductFilters(
            brandToken = brandToken,
            currentTimeInMillis = clock.currentTimeMillis(),
            productTokens = productExport.productTokens,
            productFilters = productExport.productFilters?.withoutFulfilledByFilters(),
            includeUnpublished = productExport.includeUnpublished,
            productOptionTokensByProductToken = productExport.productOptionsTokensByProductToken,
        )

        val isExportTooLarge = brandBulkProductExportSizeChecker.isExportTooLarge(exportFilters)

        if (!isExportTooLarge) {
            val useCustomProductSort = shopPreferencesFetcher.get(brandToken).useCustomProductSort ?: false
            val sortBy = if (useCustomProductSort) PRODUCT_ARRANGEMENT else NAME_ASC
            val sheets = bulkProductsExportGenerator.generate(
                exportFilters,
                sortBy,
                brandToken,
                columnFilters = columnFilters.copy(taxonomyTypes = null),
                exportTemplateType = productExport.bulkImportTemplateType,
            )
            return Synchronous { StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(sheets, it) }
        }

        if (!allowAsync) {
            throw badRequest(CATALOG_TOO_LARGE_FOR_AUTOMATED_EXPORT_MESSAGE)
        }

        if (isAsyncExportForBrandAndUserInProgress(brandToken = brandToken, userToken = userToken)) {
            throw tooManyRequests("Another catalog export is in progress")
        }

        val batchOperationToken = createAsyncExport(userToken, exportFilters, columnFilters)
        return Asynchronous(batchOperationToken)
    }

    override fun importProductsFromXlsxAsync(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        inputStream: InputStream,
        importType: ImportType,
        mode: Mode,
    ): BulkProductImportRun {
        val (batchOperationToken, run) = createBulkProductImportRun(
            brandToken = brandToken,
            importType = importType,
            userToken = userToken,
            mode = mode,
        )
        bulkProductUploadPeteRecorder.recordImportRunCreated(
            brandToken = brandToken,
            runToken = checkNotNull(run.token).toToken(),
            linesheetType = LinesheetConfigType.FAIRE_LINESHEET,
            importType = importType,
            photosBeforeRun = false,
            llmXpEnabled = settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113),
        )
        val brandOwnerLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)

        brandBulkProductsFileStore.saveToS3(run.documentId!!, inputStream)
        val job = BrandBulkProductsImportJob(
            batchOperationToken = batchOperationToken,
            localeKey = brandOwnerLocaleKey,
            submittedByUserToken = null,
            brandToken = brandToken,
            productCreationSource = null,
        )
        jobPublisher.publish(job)
        return run
    }

    override fun createImportRun(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        inputStream: InputStream?,
        importType: ImportType,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        mode: Mode,
    ): BulkProductImportRun {
        val (_, run) = createBulkProductImportRun(
            brandToken = brandToken,
            importType = importType,
            userToken = userToken,
            brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
            mode = mode,
        )
        bulkProductUploadPeteRecorder.recordImportRunCreated(
            brandToken = brandToken,
            runToken = checkNotNull(run.token).toToken(),
            linesheetType = LinesheetConfigType.FAIRE_LINESHEET,
            importType = importType,
            photosBeforeRun = false,
            llmXpEnabled = settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113),
        )

        if (inputStream != null) {
            brandBulkProductsFileStore.saveToS3(run.documentId!!, inputStream)
        }
        return run
    }

    override fun updateImportRunDocument(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        inputStream: InputStream,
    ): BulkProductImportRun {
        transactor.callPrimaryReadOnly { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
                session,
                bulkProductImportRunToken,
                brandToken,
            )

            if (dbBulkProductImportRun.status == COMPLETE) {
                throw badRequest(
                    message = CANNOT_MODIFY_IMPORTED_RUN_MESSAGE,
                    entityToken = bulkProductImportRunToken,
                )
            }

            if (dbBulkProductImportRun.status != PENDING) {
                throw badRequest(
                    message = "Cannot modify an import run which is not $PENDING",
                    entityToken = bulkProductImportRunToken,
                )
            }
        }

        val documentId = brandBulkProductsFileStore.getDocumentId(bulkProductImportRunToken)
        brandBulkProductsFileStore.saveToS3(documentId, inputStream)

        return transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, bulkProductImportRunToken)
            dbBulkProductImportRun.updateDocumentId(documentId)
            session.update(dbBulkProductImportRun)
            dbBulkProductImportRun.toWire()
        }
    }

    /**
     * Creates a list of `DocumentImportRun` instances by processing the provided documents and their classifications.
     * Only the runs the frontend can attach photos to are returned, which are the Faire-like runs. The runs
     * of Shopify, Etsy and WooCommerce exports are still created and imported, but nothing on the frontend waits for
     * them. `ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113` never widens `ENABLED_LINESHEET_INGESTION_USER_TEMPLATES`: a
     * request that classifies a document as a template outside that list is rejected before any run is created.
     *
     * @param brandToken Token representing the `Brand` for which the import runs are being created.
     * @param userToken Token representing the `User` initiating the import process.
     * @param documentTokens List of tokens representing the `Document` objects to be imported.
     * @param importType Enum specifying the type of import to be performed.
     * @param classificationToDocumentTokens List of classifications and their associated document tokens used to map
     * and validate groups of documents.
     * @param brandCatalogUpdateRequisitionToken Optional token for the `BrandCatalogUpdateRequisition` associated
     * with this operation.
     * @return List of `DocumentImportRun` objects resulting from the import creation process.
     */
    override fun createImportRunsFromDocuments(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        documentTokens: List<Token<DOCUMENT>>,
        importType: ImportType,
        classificationToDocumentTokens: List<BatchedProductImportRunRequest.ClassificationToDocumentTokens>,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
    ): List<DocumentImportRun> {
        val documentNames = internalDocumentClient.getFileNamesByTokens(documentTokens)

        val classificationMap = BatchedProductImportRunValidator.parseAndValidate(
            classificationToDocumentTokens = classificationToDocumentTokens,
            documentNames = documentNames,
            enabledTemplates = settings.get(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES) + FAIRE_TEMPLATE,
        )
        val faireTemplateDocuments =
            documentNames.filter { it.key !in classificationMap.values.flatten() }.plus(
                documentNames.filter { it.key in classificationMap[FAIRE_TEMPLATE].orEmpty() },
            )

        val documentImportRuns = createImportRunsFromFaireTemplateDocuments(
            brandToken = brandToken,
            userToken = userToken,
            importType = importType,
            faireTemplateDocuments = faireTemplateDocuments,
            brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
        ).toMutableList()

        val enabledUserTemplates = settings.get(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES)
        val userTemplateClassification =
            classificationMap.filterKeys { it in enabledUserTemplates }

        documentImportRuns.addAll(
            createImportRunsFromUserTemplateDocuments(
                brandToken = brandToken,
                userToken = userToken,
                importType = importType,
                requestDocumentTokens = documentTokens,
                userTemplateClassificationMap = userTemplateClassification,
                brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
            ),
        )

        return documentImportRuns
    }

    override fun submitRunForAsyncImport(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
        mode: Mode?,
    ) {
        bulkProductImportRunSubmitter.submit(importRunToken, brandToken, mode)
    }

    // Enqueue job to partition catalog into chunks and commence exports for each chunk
    private fun createAsyncExport(
        userToken: Token<USER>,
        exportFilters: ExportProductFilters,
        columnFilters: ExportColumnFilters?,
    ): Token<BATCH_OPERATION> {
        val brandToken = exportFilters.brandToken
        val batchOperationToken = transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            dbBatchOperation.token
        }
        jobPublisher.publish(BrandCatalogPartitionJob(exportFilters, brandToken, batchOperationToken, columnFilters))
        return batchOperationToken
    }

    /**
     * Create a DbBulkImportRun with a documentId to be used when uploading the user's file to S3.
     * [userToken] is only required if creating an async bulk product import run.
     */
    private fun createBulkProductImportRun(
        brandToken: Token<BRAND>,
        importType: ImportType,
        userToken: Token<USER>,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>? = null,
        linesheetType: LinesheetConfigType = LinesheetConfigType.FAIRE_LINESHEET,
        documentToken: Token<DOCUMENT>? = null,
        mode: Mode = COMMIT,
    ): Pair<Token<BATCH_OPERATION>, BulkProductImportRun> {
        require(importType !in DEPRECATED_IMPORT_TYPES) { "Cannot create an import run for deprecated type $importType" }
        val requisitionBrandToken = brandCatalogUpdateRequisitionToken?.let { requisitionToken ->
            val requisition = internalBrandCatalogUpdateRequisitionClient.getRequisition(requisitionToken)
                ?: throw notFound(entityToken = requisitionToken)
            requisition.brandToken?.toToken<BRAND>()
        }
        return transactor.callPrimary { session ->
            val token = Token.generate<BULK_PRODUCT_IMPORT_RUN>(BULK_PRODUCT_IMPORT_RUN_TOKEN_SIZE)
            val documentId = brandBulkProductsFileStore.getDocumentId(token)
            requireRequest(
                requisitionBrandToken == null || requisitionBrandToken == brandToken,
            ) {
                "Brand catalog update requisition does not belong to brand"
            }

            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            val persistedMode = if (importType == VALIDATION_ONLY) DRY_RUN else mode
            val dbBulkProductImportRun = importRunFactory.create(
                session = session,
                token = token,
                documentId = documentId,
                brandToken = brandToken,
                userToken = userToken,
                type = importType,
                batchOperationToken = dbBatchOperation.token,
                brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
                linesheetType = linesheetType,
                documentToken = documentToken,
                mode = persistedMode,
            )
            dbBatchOperation.token to dbBulkProductImportRun.toWire()
        }
    }

    override fun createBulkImportTemplate(brandToken: Token<BRAND>): XlsxStreamWriter {
        actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope()?.token = brandToken
        val sheets = bulkProductsExportGenerator.generateWithoutProducts(
            brandToken,
            ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )
        return sheets.toXlsxStreamWriter()
    }

    override fun createValidationOnlyBulkImportTemplate(brandToken: Token<BRAND>): XlsxStreamWriter {
        actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope()?.token = brandToken
        val sheets = bulkProductsValidationOnlyTemplateGenerator.generateTemplate(brandToken)
        return sheets.toXlsxStreamWriter()
    }

    override fun findBulkProductImportRunsFor(
        brandToken: Token<BRAND>,
        importTypes: List<ImportType>,
        importStatuses: List<BulkProductImportRun.ImportStatus>,
        userToken: Token<USER>?,
        pageNumber: Int?,
        pageSize: Int?,
        includeLiveOutcomeCounts: Boolean,
        includeLiveOutcomePreviewProducts: Boolean,
    ): BulkProductImportRunsResults {
        return transactor.callReplicaReadOnly { session ->
            val dbRuns = CatalogsBulkProductImportRunQueries.findByBrandTokenAndImportTypesSince(
                session = session,
                brandToken = brandToken,
                importTypes = importTypes,
                importStatuses = importStatuses,
                since = clock.currentDateTime().minusDays(IMPORT_RUN_DISPLAY_DURATION_IN_DAYS),
                pageNumber = pageNumber,
                pageSize = pageSize,
                userToken = userToken,
            )

            val snapshotOverviews = runsIdsToOverview(session, dbRuns.results)
            val coreImprovementsEnabled = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
            val runIdsToOverview = if (includeLiveOutcomeCounts && coreImprovementsEnabled) {
                withLiveOutcomeCounts(
                    session = session,
                    brandToken = brandToken,
                    dbRuns = dbRuns.results,
                    runIdsToOverview = snapshotOverviews,
                    includePreviewProducts = includeLiveOutcomePreviewProducts,
                )
            } else {
                snapshotOverviews
            }
            BulkProductImportRunsResults(
                runsAndOverviewsByToken = dbRuns.results.associateBy(
                    keySelector = { it.token },
                    valueTransform = { importRun ->
                        importRun.toWire() to runIdsToOverview.getValue(importRun.id)
                    },
                ),
                totalCount = dbRuns.totalCount,
            )
        }
    }

    private fun runsIdsToOverview(
        session: ReadSession,
        dbRuns: List<DbCatalogsBulkProductImportRun>,
    ): Map<Id<DbCatalogsBulkProductImportRun>, BulkProductImportRunOverview> {
        // get persisted overview count for runs if they exist
        val runIdToDbOverviewCount = CatalogsBulkProductImportRunQueries.findBulkOverviewCountsForImportRuns(
            session,
            dbRuns,
        ).associateBy { it.bulkProductImportRun.id }

        return dbRuns.associateBy(
            keySelector = { it.id },
            valueTransform = { dbImportRun ->
                // for runs which do not have persisted counts, compute the counts in real time
                runIdToDbOverviewCount[dbImportRun.id]?.toWire()
                    ?: CatalogsBulkProductImportRunQueries.computeImportRunOverviewCounts(
                        session = session,
                        importRun = dbImportRun,
                        fileLevelNotesAtRunLevel = settings.get(
                            dbImportRun.brandToken,
                            ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008,
                        ),
                    )
            },
        )
    }

    private fun withLiveOutcomeCounts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dbRuns: List<DbCatalogsBulkProductImportRun>,
        runIdsToOverview: Map<Id<DbCatalogsBulkProductImportRun>, BulkProductImportRunOverview>,
        includePreviewProducts: Boolean,
    ): Map<Id<DbCatalogsBulkProductImportRun>, BulkProductImportRunOverview> {
        val recentCompleteRuns = dbRuns
            .filter { it.status == COMPLETE }
            .sortedByDescending { it.createdAt }
            .take(MAX_RUNS_WITH_LIVE_OUTCOME_COUNTS)
        val previewRunId = recentCompleteRuns.firstOrNull { it.mode != DRY_RUN }?.id?.takeIf { includePreviewProducts }
        val liveOutcomeCountsByRunId = recentCompleteRuns.associate { run ->
            val liveOutcomeCounts = if (runIdsToOverview.getValue(run.id).hasNoCreatedProducts()) {
                NO_LIVE_OUTCOME_COUNTS
            } else {
                liveOutcomeCountsFor(
                    session = session,
                    brandToken = brandToken,
                    importRunId = run.id,
                    includePreviewProducts = run.id == previewRunId,
                )
            }
            run.id to liveOutcomeCounts
        }

        return runIdsToOverview.mapValues { (runId, overview) ->
            liveOutcomeCountsByRunId[runId]?.let { overview.copy(liveOutcomeCounts = it) } ?: overview
        }
    }

    private fun BulkProductImportRunOverview.hasNoCreatedProducts(): Boolean =
        productsCreatedCount == 0L && productsDraftCreatedCount == 0L

    private fun liveOutcomeCountsFor(
        session: ReadSession,
        brandToken: Token<BRAND>,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        includePreviewProducts: Boolean,
    ): LiveOutcomeCounts {
        val tally = BulkImportLiveOutcomeTally()
        var afterLogId: Id<DbCatalogsBulkProductImportRunLog>? = null
        do {
            val page = CreatedProductOutcomeLogQueries.findCreatedProductOutcomeLogs(
                session = session,
                importRunId = importRunId,
                afterLogId = afterLogId,
                limit = LIVE_OUTCOME_LOG_PAGE_SIZE,
            )
            tally.add(page)
            afterLogId = page.lastOrNull()?.id
        } while (page.size == LIVE_OUTCOME_LOG_PAGE_SIZE)

        val lifecycleStateByProductToken = BulkImportProductCatalogQueries.findNamesAndLifecycleStates(
            session = session,
            brandToken = brandToken,
            productTokens = tally.productTokens.mapToSet { it.toToken() },
        ).mapValues { (_, product) -> product.lifecycleState }
        val outcomes = tally.classify(lifecycleStateByProductToken)
        val counts = outcomes.toCounts()
        return if (includePreviewProducts) withPreviewProducts(session, brandToken, outcomes, counts) else counts
    }

    private fun withPreviewProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        outcomes: BulkImportLiveOutcomes,
        counts: LiveOutcomeCounts,
    ): LiveOutcomeCounts {
        return counts.copy(
            readyToPublishPreviewProducts = previewProductsWithImages(
                session = session,
                brandToken = brandToken,
                productTokens = outcomes.productTokensInRowOrder(BulkImportLiveOutcome.READY_TO_PUBLISH),
            ),
            missingFieldsPreviewProducts = previewProductsWithImages(
                session = session,
                brandToken = brandToken,
                productTokens = outcomes.productTokensInRowOrder(BulkImportLiveOutcome.MISSING_FIELDS),
            ),
        )
    }

    private fun previewProductsWithImages(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: List<String>,
    ): List<LiveOutcomeCounts.PreviewProduct> {
        return productTokens.asSequence()
            .take(MAX_LIVE_OUTCOME_PREVIEW_CANDIDATES)
            .chunked(LIVE_OUTCOME_PREVIEW_BATCH_SIZE)
            .flatMap { batch ->
                val productsByToken = BulkImportProductCatalogQueries.findProducts(
                    session = session,
                    brandToken = brandToken,
                    productTokens = batch.mapToSet { it.toToken() },
                ).associateBy { product -> product.token.id }
                batch.mapNotNull { productToken ->
                    productsByToken[productToken]?.getWiredBestImage(wireAdapter)?.let { image ->
                        LiveOutcomeCounts.PreviewProduct(productToken = productToken, image = image)
                    }
                }
            }
            .take(MAX_LIVE_OUTCOME_PREVIEW_PRODUCTS)
            .toList()
    }

    override fun getBulkProductImportRunDetails(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): BulkProductImportRunDetails {
        val runLevelLogs = transactor.callReplicaReadOnly { session ->
            val dbRunLevelLogs = CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session = session,
                importRunToken = bulkProductImportRunToken,
                fileLevelNotesAtRunLevel = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008),
            )

            dbRunLevelLogs.map { runLog ->
                RunLevelBulkProductImportRunLog(
                    runToken = runLog.bulkProductImportRun.token.id,
                    status = runLog.status,
                    statusMessage = runLog.statusMessage,
                    englishStatusMessage = runLog.englishStatusMessage,
                    issues = runLog.toIssues(),
                )
            }
        }

        val detailsAndDocumentId = transactor.callReplicaReadOnly { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
                session,
                bulkProductImportRunToken,
                brandToken,
            )
            val overview = getImportRunOverviewCounts(session, dbBulkProductImportRun)

            val resultWithoutDocumentUrl = BulkProductImportRunDetails(
                run = dbBulkProductImportRun.toWire(),
                runOverview = overview,
                runLogs = runLevelLogs,
                entityLogs = listOf(),
            )

            BulkProductImportRunDetailsAndDocumentId(resultWithoutDocumentUrl, dbBulkProductImportRun.documentId)
        }

        val signedUrl = brandBulkProductsFileStore.getSignedDocumentUrl(
            documentId = detailsAndDocumentId.documentId,
            downloadedFileName = "faire-products.xlsx",
        )
        return detailsAndDocumentId.details.copy(
            spreadsheetDownloadUrl = signedUrl?.toString(),
        )
    }

    override fun getGroupedBulkProductImportRunLogs(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<GroupedBulkProductImportRunLog> {
        val entityLevelBulkProductImportRunLogIterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken,
            bulkProductImportRunToken,
            IMPORT_RUN_LOGS_BATCH_SIZE,
        )

        return EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            entityLevelBulkProductImportRunLogIterator,
            keepErrorsPerProduct = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008),
        )
    }

    override fun getBulkProductImportRunEntityLogs(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<EntityLevelBulkProductImportRunLog> {
        val entityLevelBulkProductImportRunLogIterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken,
            bulkProductImportRunToken,
            IMPORT_RUN_LOGS_BATCH_SIZE,
        )

        return SavedRowNotesAttacher.attachNotesToSavedRows(
            entityLevelBulkProductImportRunLogIterator.asSequence().flatten().toList(),
        )
    }

    override fun getImportRunToken(
        batchOperationToken: Token<BATCH_OPERATION>,
    ): Token<BULK_PRODUCT_IMPORT_RUN>? {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunQueries.tokenByBatchOperationTokenOrNull(session, batchOperationToken)
        }
    }

  /*
   * Save the specified file to the brand's image store. Images are grouped by the [bulkProductImportRunToken], and
   * the key is modified from the original in the following way:
   * - lowercase() is called on the file name
   * - any space characters are replaced with underscores
   *
   * By normalizing the file name here, and when looking at the spreadsheet we can eliminate certain errors which
   * are easy for Brands to make while putting together their bulk product import sheets
   */
    override fun saveImage(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
        inputStream: InputStream,
    ): SaveImageResult {
        requireRunOfBrand(brandToken, bulkProductImportRunToken)
        val modifiedFileName = ImageNameNormalizer.normalize(fileName)

        val saveResult = brandBulkProductImageFileStore.save(
            brandToken = brandToken,
            bulkProductImportRunToken = bulkProductImportRunToken,
            key = modifiedFileName,
            inputStream = inputStream,
        )

        if (saveResult is SaveImageResult.Error) {
            recordImageBatchFile(brandToken, bulkProductImportRunToken, saveResult)
            return saveResult
        }

        transactor.callPrimary { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenForUpdate(
                session,
                bulkProductImportRunToken,
                brandToken,
            )

            dbBulkProductImportRun.uploadedImageCount += 1
            session.update(dbBulkProductImportRun)
        }

        recordImageBatchFile(brandToken, bulkProductImportRunToken, saveResult)
        return saveResult
    }

    /**
     * Records the file under the brand's core-improvements arm so saved and rejected uploads can be compared across
     * the experiment. A rejection is also logged with the run and the typed reason, which identify the failing run
     * without putting the brand-facing error text into logs.
     */
    private fun recordImageBatchFile(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        saveResult: SaveImageResult,
    ) {
        val coreImprovementsEnabled = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        BulkImageIngestionMetricsRecorder.recordImageBatchFile(saveResult, coreImprovementsEnabled)
        if (saveResult is SaveImageResult.Error) {
            logger.info(
                message = "Could not upload image during bulk upload",
                metadata = mapOf(
                    "bulk-product-import-run-token" to bulkProductImportRunToken.id,
                    "reason" to saveResult.reason.name,
                ),
            )
        }
    }

    override fun savePhotoUploads(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        files: List<PhotoUploadFile>,
    ): List<PhotoUploadFileResult> {
        return photoUploadsSaver.save(brandToken, documentToken, files)
    }

    // remove a specified image
    override fun deleteImage(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
    ) {
        requireRunOfBrand(brandToken, bulkProductImportRunToken)
        val modifiedFileName = ImageNameNormalizer.normalize(fileName)
        brandBulkProductImageFileStore.delete(brandToken, bulkProductImportRunToken, modifiedFileName)
    }

    /**
     * The image store keys photos by the brand and run in the path without knowing who owns the run, so the run is
     * looked up first and a missing run or one of another brand is not found before anything reaches the store. It
     * reads the primary because the modal sends photos right after creating the run, before a replica may have it.
     */
    private fun requireRunOfBrand(brandToken: Token<BRAND>, bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
                session = session,
                bulkProductImportRunToken = bulkProductImportRunToken,
                brandToken = brandToken,
            )
        }
    }

    override fun getLargeCatalogDownloadUri(
        brandToken: Token<BRAND>,
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkNumber: Int,
    ): URI? {
        val download = transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportChunkQueries.findDownload(session, brandToken, batchOperationToken, chunkNumber)
        } ?: return null
        val fileName = BulkProductExportChunkKindResolver.resolveFileName(download.batchOperationItemToken, chunkNumber)
        return brandExportedCatalogFileStore.getSignedDocumentUrl(download.documentId, fileName)?.toUri()
    }

    /***
     * Returns the expiry for the exported catalog based on the batch operation item which completed first.
     * Returns null if the export was a failure
     */
    override fun getLargeCatalogExpiryTime(batchOperationToken: Token<BATCH_OPERATION>): DateTime? {
        val itemStates = transactor.callReplicaReadOnly { session ->
            BatchOperationItemQueries
                .findByOperationTokenCriteria(session, userToken = null, operationToken = batchOperationToken)
                .list()
                .map { BulkProductExportItemState(it) }
        }
        return BulkProductExportBatchStatusResolver.resolveExpiresAt(itemStates)
    }

    override fun buildWeightsAndDimsProductExport(brandToken: Token<BRAND>): ProductExportRequest {
        throw badRequest(message = WEIGHTS_AND_DIMS_EXPORT_UNSUPPORTED_MESSAGE, entityToken = brandToken)
    }

    override fun classifyDocuments(
        brandToken: Token<BRAND>,
        documentTokens: List<Token<DOCUMENT>>,
    ): BulkProductClassifyDocumentsResponse {
        val brandOwnerLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)

        return BulkProductClassifyDocumentsResponse(
            documentClassifications = documentClassifier.classifyDocuments(
                brandToken = brandToken,
                localeKey = brandOwnerLocaleKey,
                documentTokens = documentTokens,
            ),
        )
    }

    override fun getWorkatoImportRunOutcome(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): WorkatoImportRunOutcome? {
        val robotUserToken = internalUserIdentityClient.robotUserToken
        return transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByTokenOrNull(session, runToken) ?: return@callPrimary null
            if (dbRun.brandToken != brandToken) {
                return@callPrimary null
            }
            if (dbRun.type != BULK_UPLOADER || dbRun.userToken != robotUserToken) {
                return@callPrimary null
            }

            val overview = CatalogsBulkProductImportRunQueries.findBulkOverviewCountsForImportRuns(session, listOf(dbRun))
                .singleOrNull()
            WorkatoImportRunOutcome(
                resolvedMode = dbRun.resolvedMode,
                importStatus = dbRun.status,
                hasPersistedOverview = overview != null,
                fileIsInvalid = overview?.fileIsInvalid,
                productsWithErrorsCount = overview?.productsWithErrorsCount,
                productsCreatedCount = overview?.productsCreatedCount,
                productsUpdatedCount = overview?.productsUpdatedCount,
            )
        }
    }

    private fun isAsyncExportForBrandAndUserInProgress(brandToken: Token<BRAND>, userToken: Token<USER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportChunkQueries.asyncExportInProgressExistsForBrandAndUser(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                isItemOfKind = { BulkProductExportChunkKindResolver.resolveKind(it) == BulkProductExportChunkKind.CATALOG },
                createdAfter = clock.currentDateTime().minusMinutes(
                    settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES),
                ),
            )
        }
    }

    // Return persisted overview count for importRun if it exists. Otherwise compute and return overview count without
    // persisting in the database.
    private fun getImportRunOverviewCounts(
        session: ReadSession,
        dbBulkProductImportRun: DbCatalogsBulkProductImportRun,
    ): BulkProductImportRunOverview {
        val dbRunOverview = session.createYawnCriteria(DbCatalogsBulkProductImportRunOverviewTable) { overviews ->
            addEq(overviews.deleted, false)
            val importRuns = join(overviews.bulkProductImportRun)
            addEq(importRuns.id, dbBulkProductImportRun.id)
        }.uniqueResult()

        val overview = dbRunOverview?.toWire()
            ?: CatalogsBulkProductImportRunQueries.computeImportRunOverviewCounts(
                session = session,
                importRun = dbBulkProductImportRun,
                fileLevelNotesAtRunLevel = settings.get(
                    dbBulkProductImportRun.brandToken,
                    ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008,
                ),
            )

        return overview.withProgressCounts(session, dbBulkProductImportRun)
    }

    private fun BulkProductImportRunOverview.withProgressCounts(
        session: ReadSession,
        dbBulkProductImportRun: DbCatalogsBulkProductImportRun,
    ): BulkProductImportRunOverview {
        val productsToProcessCount = dbBulkProductImportRun.productsToProcessCount ?: return this
        val productsProcessedCount = when (dbBulkProductImportRun.status) {
            IN_PROGRESS, COMPLETE -> dbBulkProductImportRun.batchOperationToken?.let { batchOperationToken ->
                BatchOperationItemQueries.countCompletedItemsByOperationToken(session, batchOperationToken)
            }
            PENDING, MAPPING, SUBMITTED -> null
        } ?: return this

        return copy(
            productsToProcessCount = productsToProcessCount,
            productsProcessedCount = productsProcessedCount,
        )
    }

    private fun createImportRunsFromFaireTemplateDocuments(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        importType: ImportType,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        faireTemplateDocuments: Map<Token<DOCUMENT>, String>,
    ): List<DocumentImportRun> {
        return faireTemplateDocuments.map { (documentToken, fileName) ->
            val (_, run) = createBulkProductImportRun(
                brandToken = brandToken,
                importType = importType,
                userToken = userToken,
                brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
                documentToken = documentToken,
            )
            bulkProductUploadPeteRecorder.recordImportRunCreated(
                brandToken = brandToken,
                runToken = checkNotNull(run.token).toToken(),
                linesheetType = LinesheetConfigType.FAIRE_LINESHEET,
                importType = importType,
                photosBeforeRun = false,
                llmXpEnabled = settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113),
            )
            brandBulkProductsFileStore.moveFileToBucket(
                sourceFileName = fileName,
                destinationFileName = run.documentId!!,
            )

            DocumentImportRun(
                documentToken = documentToken.id,
                run = run,
            )
        }
    }

    /**
     * Creates an import run for each user template document and publishes its mapper job, then returns the runs the
     * frontend can attach photos to.
     *
     * Only Faire-like runs are returned for the upload modal to attach photos to. The mapper submits platform
     * exports after mapping because the modal does not submit those runs.
     *
     * Because the frontend never sees those runs, the upload modal uploads their photos before create, into the
     * photo-uploads folder of the request's first Shopify, Etsy, WooCommerce or N41 document. When
     * `ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113` is on for the brand, the mapper job of each such run gets the folders
     * of all those documents and copies their photos into the run before it submits. Faire template and legacy
     * multi-image runs get none, since the modal still attaches their photos to the returned run.
     *
     * @param brandToken Token representing the brand for which the import runs are being created.
     * @param userToken Token representing the user initiating the process.
     * @param importType The type of import being performed.
     * @param requestDocumentTokens Every document of the create request, in request order, so the folder holding the
     * photos stays first and inside the folder cap.
     * @param userTemplateClassificationMap A map where keys represent document classifications, and values are sets
     * of document tokens.
     * @param brandCatalogUpdateRequisitionToken Optional token representing a brand catalog update requisition
     * associated with the process.
     * @return The document import runs the frontend can attach photos to.
     */
    private fun createImportRunsFromUserTemplateDocuments(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        importType: ImportType,
        requestDocumentTokens: List<Token<DOCUMENT>>,
        userTemplateClassificationMap: Map<BulkUploadDocumentClassification, Set<Token<DOCUMENT>>>,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
    ): List<DocumentImportRun> {
        val returnedImportRuns = mutableListOf<DocumentImportRun>()
        val productCreationSource = bulkProductImportRunSubmitter.currentSubmitterCreationSource(sessionDataProvider.get())
        val llmXpEnabled = settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
        val photoUploadFolders = if (llmXpEnabled) {
            ImportRunClassifier.photoUploadFolders(requestDocumentTokens, userTemplateClassificationMap)
        } else {
            listOf()
        }

        for ((classification, documentTokens) in userTemplateClassificationMap) {
            val photosBeforeRun = ImportRunClassifier.receivesPhotosBeforeRun(classification)
            val jobPhotoUploadFolders = if (photosBeforeRun) photoUploadFolders else listOf()
            val linesheetType = classification.toLinesheetConfigType()
            for (documentToken in documentTokens) {
                val (_, run) = createBulkProductImportRun(
                    brandToken = brandToken,
                    importType = importType,
                    userToken = userToken,
                    brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
                    linesheetType = linesheetType,
                    documentToken = documentToken,
                )

                val runToken = checkNotNull(run.token).toToken<BULK_PRODUCT_IMPORT_RUN>()
                bulkProductUploadPeteRecorder.recordImportRunCreated(
                    brandToken = brandToken,
                    runToken = runToken,
                    linesheetType = linesheetType,
                    importType = importType,
                    photosBeforeRun = jobPhotoUploadFolders.isNotEmpty(),
                    llmXpEnabled = llmXpEnabled,
                )

                jobPublisher.publish(
                    LinesheetMapperExecutionJobHandler.Job(
                        userToken = userToken,
                        brandToken = brandToken,
                        documentToken = documentToken,
                        documentId = run.documentId!!,
                        classificationType = linesheetType,
                        importRunToken = runToken,
                        brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
                        productCreationSource = productCreationSource,
                        photoUploadDocumentTokens = jobPhotoUploadFolders,
                    ),
                )

                if (classification.isFaireLike()) {
                    returnedImportRuns.add(
                        DocumentImportRun(
                            documentToken = documentToken.id,
                            run = run,
                        ),
                    )
                }
            }
        }

        return returnedImportRuns
    }
}

private fun BrandProductsFilterRequest.withoutFulfilledByFilters(): BrandProductsFilterRequest {
    if (brandProductFilters.none { it.productViewColumn == ProductViewColumn.FULFILLED_BY }) return this

    return copy(brandProductFilters = brandProductFilters.filter { it.productViewColumn != ProductViewColumn.FULFILLED_BY })
}

private fun List<WritableSheet>.toXlsxStreamWriter(): XlsxStreamWriter {
    return XlsxStreamWriter { streamWriter ->
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(this, streamWriter)
    }
}

private class BulkProductImportRunDetailsAndDocumentId(
    val details: BulkProductImportRunDetails,
    val documentId: String,
)
