package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.mapper.jobs.LinesheetMapperExecutionJobHandler
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.documents.InternalDocumentClient
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BatchedProductImportRunResponse.DocumentImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.SHOPIFY_LINESHEET
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PHOTOS_BEFORE_RUN_TEMPLATES = listOf(SHOPIFY_TEMPLATE, ETSY_TEMPLATE, WOO_COMMERCE_TEMPLATE, N41_TEMPLATE)

private object RealBrandBulkProductServicePhotoUploadFoldersComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServicePhotoUploadFoldersComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServicePhotoUploadFoldersComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    @Inject
    private lateinit var internalDocumentClient: InternalDocumentClient

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val peteRecorder = BulkProductUploadPeteRecorderFixture()
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)
    private val jobPublisher: JobPublisher = mockk(relaxed = true)
    private val publishedJobs = mutableListOf<LinesheetMapperExecutionJobHandler.Job>()

    private val service by lazy {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        every { jobPublisher.publish(any<LinesheetMapperExecutionJobHandler.Job>()) } answers { call ->
            publishedJobs.add(call.invocation.args[0] as LinesheetMapperExecutionJobHandler.Job)
        }
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = peteRecorder.recorder,
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = jobPublisher,
            wireAdapter = wireAdapter,
            clock = clock,
            brandBulkProductsFileStore = mockk(relaxed = true),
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
            internalBrandCatalogUpdateRequisitionClient = internalBrandCatalogUpdateRequisitionClient,
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `passes only the Shopify document's folder to the Shopify job when the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)

        val outcome = createImportRuns(listOf(SHOPIFY_TEMPLATE, FAIRE_TEMPLATE))
        val shopifyDocument = outcome.documentTokens.first()
        val faireTemplateDocument = outcome.documentTokens.last()

        assertThat(outcome.returnedRuns.map { it.documentToken }).containsExactly(faireTemplateDocument.id)
        assertThat(photoFoldersByJobDocument())
            .containsExactlyEntriesOf(mapOf(shopifyDocument to listOf(shopifyDocument)))
        assertShopifyRunCreated(photosBeforeRun = true, llmXpEnabled = true)
    }

    @Test
    fun `passes every platform folder in request order to each platform job when the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)

        val platformClassifications = listOf(N41_TEMPLATE, ETSY_TEMPLATE, WOO_COMMERCE_TEMPLATE)

        val outcome = createImportRuns(platformClassifications + FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE)
        val platformDocuments = outcome.documentTokens.take(platformClassifications.size)
        val legacyMultiImageDocument = outcome.documentTokens.last()

        assertThat(photoFoldersByJobDocument()).containsExactlyInAnyOrderEntriesOf(
            platformDocuments.associateWith { platformDocuments } + (legacyMultiImageDocument to listOf()),
        )
    }

    @Test
    fun `passes no folder to any job when the experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)

        createImportRuns(
            listOf(
                SHOPIFY_TEMPLATE,
                FAIRE_TEMPLATE,
                N41_TEMPLATE,
                ETSY_TEMPLATE,
                WOO_COMMERCE_TEMPLATE,
                FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
            ),
        )

        assertThat(publishedJobs).isNotEmpty().allMatch { it.photoUploadDocumentTokens.isEmpty() }
        assertShopifyRunCreated(photosBeforeRun = false, llmXpEnabled = false)
    }

    @Test
    fun `passes the Shopify folder when more Faire templates than the folder cap come before it`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)

        val outcome = createImportRuns(List(PhotoUploads.MAX_FOLDERS_PER_RUN + 2) { FAIRE_TEMPLATE } + SHOPIFY_TEMPLATE)
        val shopifyDocument = outcome.documentTokens.last()

        assertThat(photoFoldersByJobDocument())
            .containsExactlyEntriesOf(mapOf(shopifyDocument to listOf(shopifyDocument)))
    }

    @Test
    fun `passes the first platform folders up to the folder cap to each platform job`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val classifications = List(PhotoUploads.MAX_FOLDERS_PER_RUN + 1) { index ->
            PHOTOS_BEFORE_RUN_TEMPLATES[index % PHOTOS_BEFORE_RUN_TEMPLATES.size]
        }

        val outcome = createImportRuns(classifications)

        assertThat(publishedJobs).hasSize(PhotoUploads.MAX_FOLDERS_PER_RUN + 1).allSatisfy { job ->
            assertThat(job.photoUploadDocumentTokens)
                .containsExactlyElementsOf(outcome.documentTokens.take(PhotoUploads.MAX_FOLDERS_PER_RUN))
        }
    }

    private fun createImportRuns(classifications: List<BulkUploadDocumentClassification>): OrderedImportRunsOutcome {
        settingsMutator.writeSingleValue(
            ENABLED_LINESHEET_INGESTION_USER_TEMPLATES,
            PHOTOS_BEFORE_RUN_TEMPLATES.toSet() + FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
        )
        val documentTokens = classifications.mapIndexed { index, classification ->
            internalDocumentServiceApi.addDocument("$index-${classification.name}.csv")
        }

        val returnedRuns = service.createImportRunsFromDocuments(
            brandToken = brandBuilderProvider.get().build().token,
            userToken = Token.generate<USER>(),
            documentTokens = documentTokens,
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = classifications.zip(documentTokens) { classification, documentToken ->
                ClassificationToDocumentTokens(classification = classification, documentTokens = listOf(documentToken.id))
            },
            brandCatalogUpdateRequisitionToken = null,
        )

        return OrderedImportRunsOutcome(documentTokens, returnedRuns)
    }

    private fun photoFoldersByJobDocument(): Map<Token<DOCUMENT>, List<Token<DOCUMENT>>> =
        publishedJobs.associate { it.documentToken to it.photoUploadDocumentTokens }

    private fun assertShopifyRunCreated(photosBeforeRun: Boolean, llmXpEnabled: Boolean) {
        val shopifyJob = publishedJobs.single { it.classificationType == SHOPIFY_LINESHEET }
        val runToken = shopifyJob.importRunToken.id
        val runCreatedParameters = peteRecorder.runCreatedParameters().filter { it[1] == runToken }

        assertThat(runCreatedParameters).containsExactly(
            listOf(
                shopifyJob.brandToken.id,
                runToken,
                SHOPIFY_LINESHEET.name,
                BULK_UPLOADER.name,
                photosBeforeRun.toString(),
                llmXpEnabled.toString(),
            ),
        )
    }
}

private class OrderedImportRunsOutcome(
    val documentTokens: List<Token<DOCUMENT>>,
    val returnedRuns: List<DocumentImportRun>,
)
