package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploadsCopier
import com.faire.catalogs.bulk_products.mapper.jobs.ImportRunMappingTransition
import com.faire.catalogs.bulk_products.mapper.jobs.ImportRunMappingTransitionResolver
import com.faire.catalogs.bulk_products.mapper.jobs.LinesheetMapperExecutionJobHandler
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMappingOutcome
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkProductImportRunSubmitter
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.documents.InternalDocumentClient
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.users.InternalMilestoneServiceApi
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.InputStream

private const val UPLOADED_DOCUMENT_ID = "test/doc.xlsx"
private const val MISSING_DOCUMENT_ID = "test/doc-missing.xlsx"
private const val IMPORT_RUN_BEING_PREPARED_MESSAGE = "This import run is still being prepared"
private const val IMPORT_RUN_FILE_NOT_UPLOADED_MESSAGE = "The file for this import run has not been uploaded yet"
private const val IMPORT_RUN_NOT_PENDING_MESSAGE = "Can not submit a bulk import run which is not PENDING"

private object RealBrandBulkProductServiceSubmitComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceSubmitComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceSubmitComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalMilestoneServiceApi: InternalMilestoneServiceApi

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    @Inject
    private lateinit var internalDocumentClient: InternalDocumentClient

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var photoUploadsCopier: PhotoUploadsCopier

    @Inject
    private lateinit var llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment

    private val savedDocumentIds = mutableSetOf(UPLOADED_DOCUMENT_ID)
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk(relaxed = true)
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)
    private val jobPublisher: JobPublisher = mockk(relaxed = true)
    private val publishedJobs = mutableListOf<MqJob>()
    private val sessionDataProvider: SessionDataProvider = mockk { every { get() } returns null }
    private val productCreationSourceTracker: ProductCreationSourceTracker = mockk(relaxed = true)

    private val mapperHandler by lazy { createMapperHandler() }

    private val service by lazy {
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = sessionDataProvider,
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = jobPublisher,
            wireAdapter = wireAdapter,
            clock = clock,
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandBulkProductImageFileStore = mockk(relaxed = true),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = internalDocumentClient,
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = createSubmitter(),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    private fun createSubmitter(): BulkProductImportRunSubmitter {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        every { brandBulkProductsFileStore.getDocumentId(any()) } returns MISSING_DOCUMENT_ID
        every { brandBulkProductsFileStore.checkExistsInS3(any()) } answers { firstArg<String>() in savedDocumentIds }
        every { brandBulkProductsFileStore.saveToS3(any(), any<InputStream>()) } answers {
            savedDocumentIds.add(firstArg())
        }
        every { jobPublisher.publish(any<MqJob>()) } answers { call ->
            publishedJobs.add(call.invocation.args[0] as MqJob)
        }
        return BulkProductImportRunSubmitter(
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = jobPublisher,
            sessionDataProvider = sessionDataProvider,
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            internalMilestoneServiceApi = internalMilestoneServiceApi,
            productCreationSourceTracker = productCreationSourceTracker,
        )
    }

    private fun createMapperHandler(): LinesheetMapperExecutionJobHandler {
        return LinesheetMapperExecutionJobHandler(
            transactor = transactor,
            jobPublisher = jobPublisher,
            stringTranslator = mockk(relaxed = true),
            sheetLoggerFactory = mockk(relaxed = true),
            linesheetMapperService = mockk<LinesheetMapperService> {
                every { mapLinesheetWithOutcome(any(), any(), any(), any(), any(), any()) } returns
                    LinesheetMappingOutcome.Mapped(listOf())
            },
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            brandBulkProductImageFileStore = mockk {
                every { listPhotoUploads(any(), any()) } returns listOf()
            },
            photoUploadsCopier = photoUploadsCopier,
            clock = clock,
            llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
        )
    }

    @Test
    fun `rejects a pending run owned by the linesheet mapper and leaves it for the mapper job`() {
        val brandToken = brandBuilderProvider.get().build().token
        val etsyRunToken = createEtsyImportRun(brandToken)
        val originalBatchToken = getBatchOperationToken(etsyRunToken)

        assertThatThrownBy {
            service.submitRunForAsyncImport(etsyRunToken, brandToken)
        }.isBadRequest(IMPORT_RUN_BEING_PREPARED_MESSAGE)

        assertThat(getRunStatus(etsyRunToken)).isEqualTo(PENDING)
        assertThat(getBatchOperationToken(etsyRunToken)).isEqualTo(originalBatchToken)
        assertThat(ImportRunMappingTransitionResolver.resolve(getRunStatus(etsyRunToken)))
            .isEqualTo(ImportRunMappingTransition.START_MAPPING)
        assertThat(publishedJobs.filterIsInstance<BrandBulkProductsImportJob>()).isEmpty()
    }

    @Test
    fun `rejects submission while the run is mapping`() {
        val brandToken = brandBuilderProvider.get().build().token
        val etsyRunToken = createEtsyImportRun(brandToken)
        setRunStatus(etsyRunToken, MAPPING)

        assertThatThrownBy {
            service.submitRunForAsyncImport(etsyRunToken, brandToken)
        }.isBadRequest(IMPORT_RUN_NOT_PENDING_MESSAGE)

        assertThat(getRunStatus(etsyRunToken)).isEqualTo(MAPPING)
        assertThat(importJobsCount()).isEqualTo(0)
    }

    @Test
    fun `rejects a pending faire linesheet run whose file is not in S3`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = service.createImportRun(
            brandToken = brandToken,
            userToken = Token.generate<USER>(),
            inputStream = null,
            importType = BULK_UPLOADER,
            brandCatalogUpdateRequisitionToken = null,
            mode = COMMIT,
        ).token!!.toToken<BULK_PRODUCT_IMPORT_RUN>()
        seedOverview(runToken)
        val originalBatchToken = getBatchOperationToken(runToken)

        assertThatThrownBy {
            service.submitRunForAsyncImport(runToken, brandToken)
        }.isBadRequest(IMPORT_RUN_FILE_NOT_UPLOADED_MESSAGE)

        assertThat(getRunStatus(runToken)).isEqualTo(PENDING)
        assertThat(getBatchOperationToken(runToken)).isEqualTo(originalBatchToken)
        assertThat(hasOverview(runToken)).isTrue()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `rejects a pending run without a document id`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedPendingRun(brandToken, documentId = "")

        assertThatThrownBy {
            service.submitRunForAsyncImport(runToken, brandToken)
        }.isBadRequest(IMPORT_RUN_FILE_NOT_UPLOADED_MESSAGE)

        assertThat(getRunStatus(runToken)).isEqualTo(PENDING)
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `submits a faire linesheet run whose file is uploaded`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedPendingRun(brandToken, documentId = UPLOADED_DOCUMENT_ID)

        service.submitRunForAsyncImport(runToken, brandToken)

        assertThat(getRunStatus(runToken)).isEqualTo(SUBMITTED)
        val importJob = publishedJobs.filterIsInstance<BrandBulkProductsImportJob>().single()
        assertThat(importJob.brandToken).isEqualTo(brandToken)
        assertThat(importJob.batchOperationToken).isEqualTo(getBatchOperationToken(runToken))
    }

    @Test
    fun `rejects a second Faire linesheet submit without publishing another import job`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedPendingRun(brandToken, documentId = UPLOADED_DOCUMENT_ID)
        service.submitRunForAsyncImport(runToken, brandToken)
        val submittedBatchToken = getBatchOperationToken(runToken)

        assertThatThrownBy {
            service.submitRunForAsyncImport(runToken, brandToken)
        }.isBadRequest(IMPORT_RUN_NOT_PENDING_MESSAGE)

        assertThat(getRunStatus(runToken)).isEqualTo(SUBMITTED)
        assertThat(getBatchOperationToken(runToken)).isEqualTo(submittedBatchToken)
        assertThat(importJobsCount()).isEqualTo(1)
    }

    @Test
    fun `submit carries the submitting session creation source onto the import job`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedPendingRun(brandToken, documentId = UPLOADED_DOCUMENT_ID)
        val submitterToken = Token.generate<USER>()
        val creationSource = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = submitterToken,
            createdWith = BRAND_PORTAL_MULTIPLE_PRODUCTS,
        )
        every { sessionDataProvider.get() } returns mockk(relaxed = true) {
            every { userToken } returns submitterToken
            every { impersonatorToken } returns null
        }
        every { productCreationSourceTracker.getSourceForCurrentUserWith(BRAND_PORTAL_MULTIPLE_PRODUCTS) } returns
            creationSource

        service.submitRunForAsyncImport(runToken, brandToken)

        val importJob = publishedJobs.filterIsInstance<BrandBulkProductsImportJob>().single()
        assertThat(importJob.productCreationSource).isEqualTo(creationSource)
        assertThat(importJob.toChunkImportJob().productCreationSource).isEqualTo(creationSource)
    }

    @Test
    fun `mapper submits an Etsy run itself when the LLM Bulk Upload and Actions experiment is off`() {
        assertMapperSubmitsCreatedEtsyRunItself(experimentEnabled = false)
    }

    @Test
    fun `mapper submits an Etsy run itself when the LLM Bulk Upload and Actions experiment is on`() {
        assertMapperSubmitsCreatedEtsyRunItself(experimentEnabled = true)
    }

    @ParameterizedTest
    @EnumSource(value = LinesheetConfigType::class, names = ["FAIRE_LINESHEET"], mode = EnumSource.Mode.EXCLUDE)
    fun `rejects a pending run of any other linesheet type even when its file is uploaded`(
        linesheetType: LinesheetConfigType,
    ) {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedPendingRun(
            brandToken,
            documentId = UPLOADED_DOCUMENT_ID,
            linesheetType = linesheetType,
        )

        assertThatThrownBy {
            service.submitRunForAsyncImport(runToken, brandToken)
        }.isBadRequest(IMPORT_RUN_BEING_PREPARED_MESSAGE)

        assertThat(getRunStatus(runToken)).isEqualTo(PENDING)
        assertThat(publishedJobs).isEmpty()
    }

    private fun assertMapperSubmitsCreatedEtsyRunItself(experimentEnabled: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, experimentEnabled)
        val brandToken = brandBuilderProvider.get().build().token
        val etsyRunToken = createEtsyImportRun(brandToken)

        mapperHandler.handle(mapperJob())

        assertThat(getRunStatus(etsyRunToken)).isEqualTo(SUBMITTED)
        assertThat(importJobsCount()).isEqualTo(1)
    }

    private fun mapperJob(): LinesheetMapperExecutionJobHandler.Job {
        return publishedJobs.filterIsInstance<LinesheetMapperExecutionJobHandler.Job>().single()
    }

    private fun importJobsCount(): Int = publishedJobs.filterIsInstance<BrandBulkProductsImportJob>().size

    private fun createEtsyImportRun(brandToken: Token<BRAND>): Token<BULK_PRODUCT_IMPORT_RUN> {
        val etsyDocumentToken = internalDocumentServiceApi.addDocument("etsy-template.xlsx")
        service.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = Token.generate<USER>(),
            documentTokens = listOf(etsyDocumentToken),
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = listOf(
                ClassificationToDocumentTokens(
                    classification = ETSY_TEMPLATE,
                    documentTokens = listOf(etsyDocumentToken.id),
                ),
            ),
            brandCatalogUpdateRequisitionToken = null,
        )
        return mapperJob().importRunToken
    }

    private fun seedPendingRun(
        brandToken: Token<BRAND>,
        documentId: String,
        linesheetType: LinesheetConfigType = LinesheetConfigType.FAIRE_LINESHEET,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val userToken = Token.generate<USER>()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = documentId,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperationFactory.create(session, userToken).token,
                linesheetType = linesheetType,
            )
        }
        return runToken
    }

    private fun seedOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken),
                productsCreatedCount = 0L,
                productsDraftCreatedCount = 0L,
                productsUpdatedCount = 0L,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = 1L,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = false,
            )
        }
    }

    private fun hasOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            BulkProductImportRunTestQueries.hasOverview(session, runToken)
        }
    }

    private fun getRunStatus(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): ImportStatus {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).status
        }
    }

    private fun setRunStatus(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, status: ImportStatus) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbRun.status = status
            session.update(dbRun)
        }
    }

    private fun getBatchOperationToken(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Token<BATCH_OPERATION> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).batchOperationToken!!
        }
    }
}
