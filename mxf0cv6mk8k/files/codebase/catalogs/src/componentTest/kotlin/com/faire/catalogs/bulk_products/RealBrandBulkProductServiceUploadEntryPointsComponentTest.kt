package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.metrics.BulkImageBatchFileMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageBatchFileMetric.Outcome
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportRunSubmitter
import com.faire.catalogs.bulk_products.service.BulkProductImportRunsResults
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.NoopJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.REQUESTED
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.SYSTEM
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunOverview.LiveOutcomeCounts
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_BULK_UPLOAD_REPORT_POPUP_BANNER_DISMISSED
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_BULK_UPLOAD_STATUS_SNACK_BAR_DISMISSED
import com.faire.retrofit.FakeCall
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.users.FakeInternalMilestoneServiceApi
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.ResetBrandMilestoneCountResponse
import com.faire.users.internal_service.SetBrandMilestoneResponse
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.http.HttpStatus
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val RUN_DOCUMENT_ID = "test/doc.xlsx"
private const val PREVIEW_IMAGE_URL = "https://example.com/preview.jpg"
private const val IMAGE_FILE_NAME = "photo.jpg"
private const val IMAGE_UPLOAD_FAILURE_LOG = "Could not upload image during bulk upload"

private object RealBrandBulkProductServiceUploadEntryPointsComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceUploadEntryPointsComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceUploadEntryPointsComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var dbBulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internalMilestoneServiceApi: FakeInternalMilestoneServiceApi

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private var failingMilestoneServiceApi: InternalMilestoneServiceApi? = null

    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk(relaxed = true)
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore = mockk(relaxed = true)

    private val jobPublisher = NoopJobPublisher()

    private val service by lazy {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        every { brandBulkProductsFileStore.checkExistsInS3(RUN_DOCUMENT_ID) } returns true
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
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
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandBulkProductImageFileStore = brandBulkProductImageFileStore,
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = BulkProductImportRunSubmitter(
                transactor = transactor,
                batchOperationFactory = dbBatchOperationFactory,
                jobPublisher = jobPublisher,
                sessionDataProvider = mockk(relaxed = true),
                brandBulkProductsFileStore = brandBulkProductsFileStore,
                brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
                internalMilestoneServiceApi = failingMilestoneServiceApi ?: internalMilestoneServiceApi,
                productCreationSourceTracker = mockk(relaxed = true),
            ),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `submitting a committed spreadsheet run leaves both upload entry point milestones at zero`() {
        val (brandToken, runToken) = seedRun(mode = COMMIT)

        service.submitRunForAsyncImport(runToken, brandToken)

        assertThat(
            listOf(BRAND_BULK_UPLOAD_STATUS_SNACK_BAR_DISMISSED, BRAND_BULK_UPLOAD_REPORT_POPUP_BANNER_DISMISSED)
                .map { milestone -> internalMilestoneServiceApi.getBrandMilestone(brandToken, milestone)?.count },
        ).containsExactly(0L, 0L)
    }

    @Test
    fun `submitting a dry run leaves the upload entry point milestones alone`() {
        val (brandToken, runToken) = seedRun(mode = DRY_RUN)

        service.submitRunForAsyncImport(runToken, brandToken)

        assertThat(
            listOf(BRAND_BULK_UPLOAD_STATUS_SNACK_BAR_DISMISSED, BRAND_BULK_UPLOAD_REPORT_POPUP_BANNER_DISMISSED)
                .map { milestone -> internalMilestoneServiceApi.getBrandMilestone(brandToken, milestone) },
        ).containsOnlyNulls()
    }

    @Test
    fun `submitting still starts the run when a concurrent submit wins the milestone write`() {
        val (brandToken, runToken) = seedRun(mode = COMMIT)
        failingMilestoneServiceApi = mockk {
            every { setBrandMilestones(any()) } returns
                FakeCall.mockError<SetBrandMilestoneResponse>(code = HttpStatus.SC_CONFLICT) { "conflict" }
        }

        service.submitRunForAsyncImport(runToken, brandToken)

        assertThat(TestErrorAppender.takeMessages()).anySatisfy { assertThat(it).contains("status=409") }
        assertThat(findRunStatus(runToken)).isEqualTo(SUBMITTED)
        assertImportJobPublished(brandToken)
    }

    @Test
    fun `submitting still starts the run when a concurrent submit wins the milestone count reset`() {
        val (brandToken, runToken) = seedRun(mode = COMMIT)
        failingMilestoneServiceApi = mockk {
            every { setBrandMilestones(any()) } returns FakeCall.mockSuccess { SetBrandMilestoneResponse() }
            every { resetBrandMilestoneCount(any()) } returns
                FakeCall.mockError<ResetBrandMilestoneCountResponse>(code = HttpStatus.SC_CONFLICT) { "conflict" }
        }

        service.submitRunForAsyncImport(runToken, brandToken)

        assertThat(TestErrorAppender.takeMessages()).anySatisfy { assertThat(it).contains("status=409") }
        assertThat(findRunStatus(runToken)).isEqualTo(SUBMITTED)
        assertImportJobPublished(brandToken)
    }

    @Test
    fun `submitting rethrows a milestone write failure that is not a conflict`() {
        val (brandToken, runToken) = seedRun(mode = COMMIT)
        failingMilestoneServiceApi = mockk {
            every { setBrandMilestones(any()) } returns
                FakeCall.mockError<SetBrandMilestoneResponse>(code = HttpStatus.SC_INTERNAL_SERVER_ERROR) { "failed" }
        }

        assertThatThrownBy { service.submitRunForAsyncImport(runToken, brandToken) }
            .isInstanceOf(IllegalStateException::class.java)
        assertThat(findRunStatus(runToken)).isEqualTo(SUBMITTED)
        assertImportJobPublished(brandToken)
    }

    @Test
    fun `import run list live outcome counts follow the current lifecycle of created products`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedRun()
        val readyProductToken = seedCreatedDraftProduct(brandToken, runToken, rowNumber = 2, draftOrigin = REQUESTED)
        seedCreatedDraftProduct(brandToken, runToken, rowNumber = 3, draftOrigin = SYSTEM)
        completeRun(runToken)

        assertThat(listLiveOutcomeCounts(brandToken, runToken))
            .isEqualTo(LiveOutcomeCounts(readyToPublishCount = 1, missingFieldsCount = 1, publishedCount = 0))

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, readyProductToken)
            dbProduct.states.publish()
            session.update(dbProduct)
        }

        assertThat(listLiveOutcomeCounts(brandToken, runToken))
            .isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 1, publishedCount = 1))
    }

    @Test
    fun `import run list previews only products that have an image when asked`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedRun()
        val readyProductToken = seedCreatedDraftProduct(
            brandToken = brandToken,
            runToken = runToken,
            rowNumber = 2,
            draftOrigin = REQUESTED,
            images = listOf(Image(url = PREVIEW_IMAGE_URL, type = Image.Type.HERO)),
        )
        seedCreatedDraftProduct(brandToken, runToken, rowNumber = 3, draftOrigin = SYSTEM)
        val missingProductWithImageToken = seedCreatedDraftProduct(
            brandToken = brandToken,
            runToken = runToken,
            rowNumber = 4,
            draftOrigin = SYSTEM,
            images = listOf(Image(url = PREVIEW_IMAGE_URL, type = Image.Type.HERO)),
        )
        completeRun(runToken)

        val counts = listLiveOutcomeCounts(brandToken, runToken, includePreviewProducts = true)

        assertThat(counts?.readyToPublishPreviewProducts?.map { it.productToken to it.image?.url })
            .containsExactly(readyProductToken.id to PREVIEW_IMAGE_URL)
        assertThat(counts?.missingFieldsPreviewProducts?.map { it.productToken to it.image?.url })
            .containsExactly(missingProductWithImageToken.id to PREVIEW_IMAGE_URL)
        assertThat(listLiveOutcomeCounts(brandToken, runToken)?.readyToPublishPreviewProducts).isEmpty()
    }

    @Test
    fun `import run list skips the log read when the overview has no created products`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedRun()
        seedCreatedDraftProduct(brandToken, runToken, rowNumber = 2, draftOrigin = REQUESTED)
        completeRun(runToken)
        transactor.callPrimary { session ->
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken),
                fileIsInvalid = false,
                productsCreatedCount = 0,
                productsDraftCreatedCount = 0,
                productsUpdatedCount = 1,
                productsUnchangedCount = 0,
                productsWithErrorsCount = 0,
                productsDeletedCount = 0,
                productsWithWarningsCount = 0,
                productsWithQualityIssuesCount = 0,
            )
        }

        assertThat(listLiveOutcomeCounts(brandToken, runToken))
            .isEqualTo(LiveOutcomeCounts(readyToPublishCount = 0, missingFieldsCount = 0, publishedCount = 0))
    }

    @Test
    fun `import run list leaves live outcome counts unset when core improvements are off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedRun()
        seedCreatedDraftProduct(brandToken, runToken, rowNumber = 2, draftOrigin = REQUESTED)
        completeRun(runToken)

        assertThat(listLiveOutcomeCounts(brandToken, runToken)).isNull()
    }

    @Test
    fun `import run list only adds live outcome counts to the most recent completed runs`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val runTokensOldestFirst = (1..21).map {
            clock.advance(1, TimeUnit.MINUTES)
            val (_, runToken) = seedRun(brandToken = brandToken)
            completeRun(runToken)
            runToken
        }

        val runsAndOverviews = listRuns(brandToken, includeLiveOutcomeCounts = true).runsAndOverviewsByToken

        assertThat(runsAndOverviews.getValue(runTokensOldestFirst.first()).second.liveOutcomeCounts).isNull()
        assertThat(runTokensOldestFirst.drop(1).map { runsAndOverviews.getValue(it).second.liveOutcomeCounts })
            .doesNotContainNull()
    }

    @Test
    fun `import runs older than 30 days are not listed`() {
        val (brandToken, runToken) = seedRun()

        clock.advance(29, TimeUnit.DAYS)
        assertThat(listRunTokens(brandToken)).containsExactly(runToken)

        clock.advance(2, TimeUnit.DAYS)
        assertThat(listRunTokens(brandToken)).isEmpty()
    }

    @Test
    fun `import statuses param is respected`() {
        val brandToken = brandBuilderProvider.get().build().token
        val pendingRunToken = seedRun(brandToken = brandToken).second
        val completeRunToken = seedRun(brandToken = brandToken).second
        completeRun(completeRunToken)

        assertThat(listRunTokens(brandToken)).containsExactlyInAnyOrder(pendingRunToken, completeRunToken)
        assertThat(listRunTokens(brandToken, listOf(PENDING))).containsExactly(pendingRunToken)
        assertThat(listRunTokens(brandToken, listOf(COMPLETE))).containsExactly(completeRunToken)
    }

    @Test
    fun `import runs are paged newest first with the total count`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runTokensOldestFirst = (1..3).map {
            clock.advance(1, TimeUnit.DAYS)
            seedRun(brandToken = brandToken).second
        }

        val firstPage = listRuns(brandToken, pageNumber = 1, pageSize = 2)
        val secondPage = listRuns(brandToken, pageNumber = 2, pageSize = 2)

        assertThat(firstPage.runsAndOverviewsByToken.keys)
            .containsExactlyInAnyOrder(runTokensOldestFirst[2], runTokensOldestFirst[1])
        assertThat(secondPage.runsAndOverviewsByToken.keys).containsExactly(runTokensOldestFirst[0])
        assertThat(listOf(firstPage.totalCount, secondPage.totalCount)).containsOnly(3L)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `saving an image batch file records it as saved under the brand's core improvements arm`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedRun()
        every { brandBulkProductImageFileStore.save(brandToken, runToken, IMAGE_FILE_NAME, any()) } returns
            SaveImageResult.Success(IMAGE_FILE_NAME)

        service.saveImage(brandToken, runToken, IMAGE_FILE_NAME, ByteArray(0).inputStream())

        imageBatchFileMetric(Outcome.SAVED, reason = null, coreImprovements = true).hasCountOf(1)
        assertThat(TestInfoAppender.takeLastEntryContaining { it.message == IMAGE_UPLOAD_FAILURE_LOG }).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `rejecting an image batch file records and logs the file store's reason without the error message`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedRun()
        every { brandBulkProductImageFileStore.save(brandToken, runToken, IMAGE_FILE_NAME, any()) } returns
            SaveImageResult.Error(
                error = BulkImportError(englishMessage = "unsupported", localizedMessage = "unsupported"),
                reason = BulkImageFailureReason.UNSUPPORTED_FORMAT,
            )

        service.saveImage(brandToken, runToken, IMAGE_FILE_NAME, ByteArray(0).inputStream())

        imageBatchFileMetric(Outcome.REJECTED, BulkImageFailureReason.UNSUPPORTED_FORMAT, coreImprovements = false)
            .hasCountOf(1)
        imageBatchFileMetric(Outcome.SAVED, reason = null, coreImprovements = false).recordedNoMetrics()
        val failureLog = TestInfoAppender.takeLastEntryContaining { it.message == IMAGE_UPLOAD_FAILURE_LOG }!!
        assertThat(failureLog.metadata)
            .containsEntry("bulk-product-import-run-token", runToken.id)
            .containsEntry("reason", BulkImageFailureReason.UNSUPPORTED_FORMAT.name)
            .doesNotContainKey("error-message")
    }

    private fun imageBatchFileMetric(
        outcome: Outcome,
        reason: BulkImageFailureReason?,
        coreImprovements: Boolean,
    ): MetricAssert.CounterAssert<BulkImageBatchFileMetric, Long> =
        assertThatMetric(BulkImageBatchFileMetric).withLabels(
            BulkImageBatchFileMetric.Labels.OUTCOME withValue outcome,
            BulkImageBatchFileMetric.Labels.REASON withValue reason,
            BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS withValue coreImprovements,
        )

    private fun listRunTokens(
        brandToken: Token<BRAND>,
        importStatuses: List<ImportStatus> = listOf(),
    ): Set<Token<BULK_PRODUCT_IMPORT_RUN>> {
        return listRuns(brandToken, importStatuses = importStatuses).runsAndOverviewsByToken.keys
    }

    private fun listRuns(
        brandToken: Token<BRAND>,
        importStatuses: List<ImportStatus> = listOf(),
        pageNumber: Int? = null,
        pageSize: Int? = null,
        includeLiveOutcomeCounts: Boolean = false,
        includeLiveOutcomePreviewProducts: Boolean = false,
    ): BulkProductImportRunsResults {
        return service.findBulkProductImportRunsFor(
            brandToken = brandToken,
            importTypes = listOf(BULK_UPLOADER),
            importStatuses = importStatuses,
            userToken = null,
            pageNumber = pageNumber,
            pageSize = pageSize,
            includeLiveOutcomeCounts = includeLiveOutcomeCounts,
            includeLiveOutcomePreviewProducts = includeLiveOutcomePreviewProducts,
        )
    }

    private fun seedRun(
        mode: Mode? = null,
        brandToken: Token<BRAND> = brandBuilderProvider.get().build().token,
    ): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val userToken = Token.generate<USER>()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = RUN_DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperationFactory.create(session, userToken).token,
                mode = mode,
            )
        }
        return brandToken to runToken
    }

    private fun seedCreatedDraftProduct(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowNumber: Int,
        draftOrigin: DraftOrigin,
        images: List<Image> = listOf(),
    ): Token<PRODUCT> {
        val productToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(images)
            .build(brandToken)
            .token!!
            .toToken<PRODUCT>()
        return transactor.callPrimary { session ->
            dbBulkProductImportRunLogFactory.createRowSuccessLog(
                session = session,
                bulkProductImportRunToken = runToken,
                rowNumber = rowNumber,
                rowKey = productToken.id,
                rootEntityToken = productToken.id,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = draftOrigin,
            )
            productToken
        }
    }

    private fun findRunStatus(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): ImportStatus {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).status
        }
    }

    private fun assertImportJobPublished(brandToken: Token<BRAND>) {
        assertThat(jobPublisher.jobsPublished.filterIsInstance<BrandBulkProductsImportJob>().map { it.brandToken })
            .containsExactly(brandToken)
    }

    private fun completeRun(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).status = COMPLETE
        }
    }

    private fun listLiveOutcomeCounts(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        includePreviewProducts: Boolean = false,
    ): LiveOutcomeCounts? {
        val results = listRuns(
            brandToken,
            includeLiveOutcomeCounts = true,
            includeLiveOutcomePreviewProducts = includePreviewProducts,
        )
        return results.runsAndOverviewsByToken.getValue(runToken).second.liveOutcomeCounts
    }
}
