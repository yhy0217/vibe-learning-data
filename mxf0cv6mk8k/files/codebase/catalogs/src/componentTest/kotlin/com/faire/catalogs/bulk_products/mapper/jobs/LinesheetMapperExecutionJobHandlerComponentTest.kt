package com.faire.catalogs.bulk_products.mapper.jobs

import com.amazonaws.services.s3.model.ListObjectsV2Request
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BrandBulkProductsImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.images.PhotoUploadsCopier
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMappingOutcome
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.common.test.ResettableFake
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_UNREADABLE
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.ETSY_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.N41_LINESHEET
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val DOCUMENT_ID = "2026/11/11/bpir_test/doc"
private const val BUCKET_NAME = "faire-us-east-1-test-catalogs-brandimagestore"
private const val LEGACY_BUCKET_NAME = "faire-us-east-1-test-brandimagestore"
private const val COPY_SUMMARY_MESSAGE = "Copied photo uploads into the import run"
private const val N41_FILE_NOT_READ_MESSAGE =
    "We couldn’t read this N41 file. N41 import is in beta, so contact Faire support and we’ll look into it."
private const val GENERIC_ERROR_READING_FILE_MESSAGE =
    "Something went wrong while reading your file. Upload it again. If it keeps happening, contact Faire support."
private val PHOTO_BYTES = "photo".toByteArray()
private val LATCH_TIMEOUT: Duration = Duration.ofSeconds(10)

@Singleton
private class LinesheetMapperServiceFake @Inject constructor() : ResettableFake {
    val mock: LinesheetMapperService = mockkClass(LinesheetMapperService::class)
    override fun reset() = clearMocks(mock)
}

@Singleton
private class BrandBulkProductsFileStoreFake @Inject constructor() : ResettableFake {
    val mock: BrandBulkProductsFileStore = mockkClass(BrandBulkProductsFileStore::class, relaxed = true)
    override fun reset() = clearMocks(mock)
}

@Singleton
private class BrandCatalogLocaleKeyProviderFake @Inject constructor() : ResettableFake {
    val mock: BrandCatalogLocaleKeyProvider = mockk()
    override fun reset() = clearMocks(mock)
}

private object LinesheetMapperExecutionJobHandlerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(Modules.override(TestCatalogsAppModule).with(LinesheetMapperExecutionJobHandlerFakesModule))
    }
}

private object LinesheetMapperExecutionJobHandlerFakesModule : KAbstractModule() {
    @Provides
    @Singleton
    fun provideLinesheetMapperService(fake: LinesheetMapperServiceFake): LinesheetMapperService = fake.mock

    @Provides
    @Singleton
    fun provideBrandBulkProductsFileStore(fake: BrandBulkProductsFileStoreFake): BrandBulkProductsFileStore = fake.mock

    @Provides
    @Singleton
    fun provideBrandCatalogLocaleKeyProvider(fake: BrandCatalogLocaleKeyProviderFake): BrandCatalogLocaleKeyProvider =
        fake.mock
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ExtendWith(TestMetricsExtension::class)
internal class LinesheetMapperExecutionJobHandlerComponentTest {
    @MiskTestModule
    private val module = LinesheetMapperExecutionJobHandlerComponentTestModule

    @Inject
    private lateinit var handler: LinesheetMapperExecutionJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var linesheetMapperServiceFake: LinesheetMapperServiceFake

    @Inject
    private lateinit var brandCatalogLocaleKeyProviderFake: BrandCatalogLocaleKeyProviderFake

    @Inject
    private lateinit var brandBulkProductsFileStoreFake: BrandBulkProductsFileStoreFake

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var sheetLoggerFactory: SheetLogger.Factory

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var imageFileStore: BrandBulkProductImageFileStore

    @Inject
    private lateinit var photoUploadsCopier: PhotoUploadsCopier

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment

    private var mappingCount = 0

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestWarningAppender.reset()
        TestInfoAppender.reset()
        every { brandCatalogLocaleKeyProviderFake.mock.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
    }

    @Test
    fun `handle skips without touching the run when it is not pending`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.SUBMITTED)

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result).isEqualTo(JobRun.skip("Import run status is not PENDING"))
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(0)
    }

    @Test
    fun `handle submits the run when mapping succeeds and the run was already mapping`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)
        stubSuccessfulMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
    }

    @Test
    fun `handle submits the run when mapping succeeds from a pending run`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        stubSuccessfulMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
    }

    @Test
    fun `handle fails the run and logs a file error when mapping fails`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        every {
            linesheetMapperServiceFake.mock.mapLinesheetWithOutcome(
                locale = any(),
                brandName = any(),
                brandToken = any(),
                documentToken = any(),
                configType = any(),
                brandShopCurrency = any(),
            )
        } returns LinesheetMappingOutcome.Failed(LinesheetMapperFailureMetric.Reason.MAPPING_FAILED)

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(0)
        assertThat(runLevelLogCount(importRunToken)).isEqualTo(1)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle logs the run, brand and document of a linesheet it fails to map`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val job = buildJob(brandToken, importRunToken)
        every {
            linesheetMapperServiceFake.mock.mapLinesheetWithOutcome(
                locale = any(),
                brandName = any(),
                brandToken = any(),
                documentToken = any(),
                configType = any(),
                brandShopCurrency = any(),
            )
        } returns LinesheetMappingOutcome.Failed(LinesheetMapperFailureMetric.Reason.MAPPING_FAILED)

        handler.handle(job)

        val warning = TestWarningAppender.takeEntries().single { it.message == "Failed to map linesheet" }
        assertThat(warning.metadata)
            .containsEntry(CustomLogDetails.key("linesheet-type"), ETSY_LINESHEET.name)
            .containsEntry(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
            .containsEntry(CustomLogDetails.key("document-token"), job.documentToken.id)
            .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle logs one submit failure and fails the run when it went back to pending before the submit`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val job = buildJob(brandToken, importRunToken)
        stubSuccessfulMapping { setImportRunStatus(importRunToken, ImportStatus.PENDING) }

        assertSubmitFailure(job, ImportStatus.PENDING)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle logs one submit failure when the mapping run has no batch operation`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING, hasBatchOperation = false)
        stubSuccessfulMapping()

        assertSubmitFailure(buildJob(brandToken, importRunToken), ImportStatus.MAPPING)
    }

    @ParameterizedTest
    @EnumSource(ImportStatus::class, names = ["SUBMITTED", "IN_PROGRESS", "COMPLETE"])
    @WithLogLevel(LogLevel.WARN)
    fun `handle leaves a run another delivery submitted while it was being mapped`(foundStatus: ImportStatus) {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)
        stubSuccessfulMapping { setImportRunStatus(importRunToken, foundStatus) }

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(foundStatus)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(0)
        assertThat(runLevelLogCount(importRunToken)).isEqualTo(0)
        assertNoSubmitFailureCounted()
        assertWarnedLeftByAnotherDelivery(importRunToken, foundStatus)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle submits once and leaves the run when a second delivery submits it during the first's mapping`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)
        val job = buildJob(brandToken, importRunToken)
        stubSuccessfulMapping {
            if (mappingCount == 1) {
                handler.handle(job)
            }
        }

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
        assertThat(runLevelLogCount(importRunToken)).isEqualTo(0)
        assertNoSubmitFailureCounted()
        assertWarnedLeftByAnotherDelivery(importRunToken, ImportStatus.SUBMITTED)
    }

    @Test
    fun `onDeadLettered records a dead-lettered failure and fails the run`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)

        deadLetter(buildJob(brandToken, importRunToken))

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertThatOnlyFailure(LinesheetMapperFailureMetric.Reason.DEAD_LETTERED)
    }

    @Test
    fun `onDeadLettered still counts the exhausted job when the run cannot be failed`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)
        val failure = IllegalStateException("Cannot resolve the locale for the import failure")
        every { brandCatalogLocaleKeyProviderFake.mock.getDefaultLocaleKey(brandToken) } throws failure

        assertThatThrownBy { deadLetter(buildJob(brandToken, importRunToken)) }.isSameAs(failure)

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.MAPPING)
        assertThatOnlyFailure(LinesheetMapperFailureMetric.Reason.DEAD_LETTERED)
    }

    @Test
    fun `onDeadLettered still fails the run when recording the failure throws`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING)

        withFailingRecording {
            deadLetter(buildJob(brandToken, importRunToken))
        }

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
    }

    @ParameterizedTest
    @EnumSource(ImportStatus::class, names = ["SUBMITTED", "IN_PROGRESS", "COMPLETE"])
    @WithLogLevel(LogLevel.WARN)
    fun `onDeadLettered leaves a run another attempt submitted and still records the dead letter`(foundStatus: ImportStatus) {
        val (brandToken, importRunToken) = seedImportRun(status = foundStatus)

        deadLetter(buildJob(brandToken, importRunToken))

        assertThat(importRunStatus(importRunToken)).isEqualTo(foundStatus)
        assertThat(runLevelLogCount(importRunToken)).isEqualTo(0)
        assertThatOnlyFailure(LinesheetMapperFailureMetric.Reason.DEAD_LETTERED)
        assertWarnedLeftByAnotherDelivery(importRunToken, foundStatus)
    }

    @Test
    fun `handle submits the run itself even when the job payload still carries the retired hold field`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        stubSuccessfulMapping()
        val jobJson = gson.toJsonTree(buildJob(brandToken, importRunToken)).asJsonObject
        jobJson.addProperty("holdAfterMapping", true)
        val legacyJob = gson.fromJson(jobJson.toString(), LinesheetMapperExecutionJobHandler.Job::class.java)

        val result = handler.handle(legacyJob)

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle copies a folder's photos into the run in the catalogs bucket, counts them and then submits the run`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("a.jpg", "b.jpg", "c.jpg"))
        stubSuccessfulMapping()

        val result = photoCopyingHandler().handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(runPhotoNames(brandToken, importRunToken)).containsExactlyInAnyOrder("a.jpg", "b.jpg", "c.jpg")
        assertThat(amazonS3.doesObjectExist(LEGACY_BUCKET_NAME, "${brandToken.id}/${importRunToken.id}/a.jpg")).isFalse()
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(3)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
        assertThat(copySummary())
            .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
            .containsEntry(CustomLogDetails.key("photo-upload-document-tokens"), documentToken.id)
            .containsEntry(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
            .containsEntry(CustomLogDetails.key("photo-uploads-copied"), 3)
            .containsEntry(CustomLogDetails.key("photo-uploads-failed"), 0)
            .containsEntry(CustomLogDetails.key("photo-uploads-skipped-for-time"), 0)
            .containsEntry(CustomLogDetails.key("photo-uploads-left-out-over-caps"), 0)
            .containsKey(CustomLogDetails.key("photo-uploads-copy-elapsed-ms"))
    }

    @Test
    fun `handle adds the copied photos to the photos already uploaded to the run`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("a.jpg", "b.jpg"))
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, importRunToken)
            dbRun.uploadedImageCount = 5
            session.update(dbRun)
        }
        stubSuccessfulMapping()

        photoCopyingHandler().handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertThat(uploadedImageCount(importRunToken)).isEqualTo(7)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle neither lists nor copies photos for a job without photo upload folders`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        stubSuccessfulMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(runPhotoNames(brandToken, importRunToken)).isEmpty()
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(0)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        // Empty input does no storage work even if the mapper enters the copy phase.
        assertThat(TestInfoAppender.takeEntries().filter { it.message == COPY_SUMMARY_MESSAGE }).isEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle copies the other photos and submits the run when one copy fails`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("a.jpg", "b.jpg", "c.jpg"))
        val copyFailure = IllegalStateException("copy failed")
        stubSuccessfulMapping()

        photoCopyingHandler { name -> if (name == "b.jpg") throw copyFailure }
            .handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertThat(runPhotoNames(brandToken, importRunToken)).containsExactlyInAnyOrder("a.jpg", "c.jpg")
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(2)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        val warning = TestWarningAppender.takeEntries().single { it.message == COPY_SUMMARY_MESSAGE }
        assertThat(warning.throwable).isSameAs(copyFailure)
        assertThat(warning.metadata)
            .containsEntry(CustomLogDetails.key("photo-uploads-copied"), 2)
            .containsEntry(CustomLogDetails.key("photo-uploads-failed"), 1)
        assertThat(TestInfoAppender.takeEntries().filter { it.message == COPY_SUMMARY_MESSAGE }).isEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle stops copying at the copy time budget and submits the run with the photos copied so far`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, photoNames(PhotoUploads.MAX_PARALLEL_COPIES + 2))
        stubSuccessfulMapping()

        photoCopyingHandlerAdvancingClockOnceTheFirstCopiesStart(PhotoUploads.COPY_TIME_BUDGET.plusMinutes(1))
            .handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertStoppedAfterTheFirstCopies(brandToken, importRunToken)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle stops copying at the deadline after the job started even within the copy time budget`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, photoNames(PhotoUploads.MAX_PARALLEL_COPIES + 2))
        val mappingTime = PhotoUploads.COPY_DEADLINE_AFTER_JOB_START.minusMinutes(5)
        stubSuccessfulMapping { clock.advance(mappingTime) }

        photoCopyingHandlerAdvancingClockOnceTheFirstCopiesStart(Duration.ofMinutes(6))
            .handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertStoppedAfterTheFirstCopies(brandToken, importRunToken)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle ends without submitting the run or counting a failed copy when a copy is interrupted`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("a.jpg", "b.jpg"))
        val interruptingHandler = photoCopyingHandler { name ->
            if (name == "a.jpg") throw InterruptedException("job timed out")
        }
        stubSuccessfulMapping()

        assertThatThrownBy {
            interruptingHandler
                .handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))
        }.isInstanceOf(InterruptedException::class.java)

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.MAPPING)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(0)
        assertThat(TestInfoAppender.takeEntries().filter { it.message == COPY_SUMMARY_MESSAGE }).isEmpty()
    }

    @Test
    fun `handle skips a photo whose name fails the name rule`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("._a.jpg", "a.jpg"))
        stubSuccessfulMapping()

        photoCopyingHandler().handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)))

        assertThat(runPhotoNames(brandToken, importRunToken)).containsExactly("a.jpg")
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(1)
    }

    @Test
    fun `handle copies a name two folders hold once, from the first folder in the job's order`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val firstDocumentToken = Token.generate<DOCUMENT>()
        val secondDocumentToken = Token.generate<DOCUMENT>()
        imageFileStore.savePhotoUpload(brandToken, firstDocumentToken, "a.jpg", "first".toByteArray())
        imageFileStore.savePhotoUpload(brandToken, secondDocumentToken, "a.jpg", "second".toByteArray())
        imageFileStore.savePhotoUpload(brandToken, secondDocumentToken, "b.jpg", PHOTO_BYTES)
        stubSuccessfulMapping()

        photoCopyingHandler().handle(
            buildJob(
                brandToken,
                importRunToken,
                photoUploadDocumentTokens = listOf(firstDocumentToken, secondDocumentToken),
            ),
        )

        assertThat(runPhotoNames(brandToken, importRunToken)).containsExactlyInAnyOrder("a.jpg", "b.jpg")
        assertThat(runPhotoBytes(brandToken, importRunToken, "a.jpg")).isEqualTo("first".toByteArray())
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(2)
    }

    /**
     * The shared selector owns the fixed run limit; crossing it here checks that the mapper honors its exclusions
     * in storage, the persisted count, and the copy summary.
     */
    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle leaves out and counts the photos past the run's photo cap`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val firstFolder = storeFolder(brandToken, photoNames(PhotoUploads.MAX_PHOTOS_PER_RUN - 1))
        val secondFolder = storeFolder(brandToken, listOf("last-kept.jpg", "over-cap-a.jpg", "over-cap-b.jpg"))
        stubSuccessfulMapping()

        val job = buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(firstFolder, secondFolder))
        photoCopyingHandler().handle(job)

        assertThat(runPhotoNames(brandToken, importRunToken))
            .hasSize(PhotoUploads.MAX_PHOTOS_PER_RUN)
            .contains("last-kept.jpg")
            .doesNotContain("over-cap-a.jpg", "over-cap-b.jpg")
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(PhotoUploads.MAX_PHOTOS_PER_RUN.toLong())
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(copySummary())
            .containsEntry(CustomLogDetails.key("photo-uploads-copied"), PhotoUploads.MAX_PHOTOS_PER_RUN)
            .containsEntry(CustomLogDetails.key("photo-uploads-left-out-over-caps"), 2)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle lists only the run's folder cap of the job's folders`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentTokens = (0..PhotoUploads.MAX_FOLDERS_PER_RUN).map { storeFolder(brandToken, listOf("photo-$it.jpg")) }
        stubSuccessfulMapping()

        photoCopyingHandler().handle(buildJob(brandToken, importRunToken, photoUploadDocumentTokens = documentTokens))

        assertThat(runPhotoNames(brandToken, importRunToken))
            .hasSize(PhotoUploads.MAX_FOLDERS_PER_RUN)
            .doesNotContain("photo-${PhotoUploads.MAX_FOLDERS_PER_RUN}.jpg")
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(PhotoUploads.MAX_FOLDERS_PER_RUN.toLong())
        assertThat(copySummary()).containsEntry(CustomLogDetails.key("photo-upload-folders-left-out-over-cap"), 1)
    }

    @Test
    fun `handle copies nothing and submits the run for a job published before the photo upload field existed`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val documentToken = storeFolder(brandToken, listOf("a.jpg"))
        stubSuccessfulMapping()
        val jobJson = gson.toJsonTree(
            buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(documentToken)),
        ).asJsonObject
        jobJson.keySet().filter { it.contains("photo", ignoreCase = true) }.forEach { jobJson.remove(it) }
        val legacyJob = gson.fromJson(jobJson, LinesheetMapperExecutionJobHandler.Job::class.java)

        val result = handler.handle(legacyJob)

        assertThat(legacyJob.photoUploadDocumentTokens).isEmpty()
        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(runPhotoNames(brandToken, importRunToken)).isEmpty()
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
    }

    @Test
    fun `a job with photo upload folders round-trips through Gson`() {
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING)
        val job = buildJob(brandToken, importRunToken, photoUploadDocumentTokens = listOf(Token.generate(), Token.generate()))

        val roundTripped = gson.fromJson(gson.toJson(job), LinesheetMapperExecutionJobHandler.Job::class.java)

        assertThat(roundTripped).isEqualTo(job)
    }

    @Test
    fun `handle logs N41 unreadable file error when mapping an N41 linesheet fails and the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING, linesheetType = N41_LINESHEET)
        stubFailedMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken, classificationType = N41_LINESHEET))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, N41_FILE_NOT_READ_MESSAGE)
    }

    @Test
    fun `handle logs generic error reading file message when mapping an N41 linesheet fails and the experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING, linesheetType = N41_LINESHEET)
        stubFailedMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken, classificationType = N41_LINESHEET))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, GENERIC_ERROR_READING_FILE_MESSAGE)
    }

    @Test
    fun `handle logs generic error reading file message when mapping a non-N41 linesheet fails and the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING, linesheetType = ETSY_LINESHEET)
        stubFailedMapping()

        val result = handler.handle(buildJob(brandToken, importRunToken, classificationType = ETSY_LINESHEET))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, GENERIC_ERROR_READING_FILE_MESSAGE)
    }

    @Test
    fun `onDeadLettered logs N41 unreadable file error for an N41 linesheet when the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING, linesheetType = N41_LINESHEET)

        deadLetter(buildJob(brandToken, importRunToken, classificationType = N41_LINESHEET))

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, N41_FILE_NOT_READ_MESSAGE)
    }

    @Test
    fun `onDeadLettered logs generic error reading file message for an N41 linesheet when the experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.MAPPING, linesheetType = N41_LINESHEET)

        deadLetter(buildJob(brandToken, importRunToken, classificationType = N41_LINESHEET))

        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, GENERIC_ERROR_READING_FILE_MESSAGE)
    }

    @Test
    fun `handle keeps generic error reading file message when submitting an N41 linesheet fails and the experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val (brandToken, importRunToken) = seedImportRun(status = ImportStatus.PENDING, linesheetType = N41_LINESHEET)
        stubSuccessfulMapping { setImportRunStatus(importRunToken, ImportStatus.PENDING) }

        val result = handler.handle(buildJob(brandToken, importRunToken, classificationType = N41_LINESHEET))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertSingleRunLevelFileError(importRunToken, GENERIC_ERROR_READING_FILE_MESSAGE)
    }

    private fun storeFolder(brandToken: Token<BRAND>, names: List<String>): Token<DOCUMENT> {
        val documentToken = Token.generate<DOCUMENT>()
        for (name in names) {
            imageFileStore.savePhotoUpload(brandToken, documentToken, name, PHOTO_BYTES)
        }
        return documentToken
    }

    private fun photoNames(count: Int): List<String> = (1..count).map { "photo-$it.jpg" }

    private fun photoCopyingHandler(beforeCopy: (name: String) -> Unit = {}): LinesheetMapperExecutionJobHandler {
        return handlerUsing(imageFileStore = imageFileStoreRunningBeforeEachCopy(beforeCopy))
    }

    private fun imageFileStoreRunningBeforeEachCopy(beforeCopy: (name: String) -> Unit): BrandBulkProductImageFileStore {
        val fakeAmazonS3Writes = Any()
        return spyk(imageFileStore) {
            every { copyPhotoUploadToRun(any(), any(), any(), any()) } answers {
                beforeCopy(thirdArg())
                synchronized(fakeAmazonS3Writes) { callOriginal() }
            }
        }
    }

    private fun photoCopyingHandlerAdvancingClockOnceTheFirstCopiesStart(by: Duration): LinesheetMapperExecutionJobHandler {
        val firstCopiesStarted = CountDownLatch(PhotoUploads.MAX_PARALLEL_COPIES)
        val clockAdvanced = CountDownLatch(1)
        val advancingCopyClaimed = AtomicBoolean(false)
        return photoCopyingHandler {
            firstCopiesStarted.countDown()
            if (advancingCopyClaimed.compareAndSet(false, true)) {
                awaitLatch(firstCopiesStarted)
                clock.advance(by)
                clockAdvanced.countDown()
            } else {
                awaitLatch(clockAdvanced)
            }
        }
    }

    private fun assertStoppedAfterTheFirstCopies(brandToken: Token<BRAND>, importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        assertThat(runPhotoNames(brandToken, importRunToken)).hasSize(PhotoUploads.MAX_PARALLEL_COPIES)
        assertThat(uploadedImageCount(importRunToken)).isEqualTo(PhotoUploads.MAX_PARALLEL_COPIES.toLong())
        assertThat(importRunStatus(importRunToken)).isEqualTo(ImportStatus.SUBMITTED)
        assertThat(copySummary())
            .containsEntry(CustomLogDetails.key("photo-uploads-copied"), PhotoUploads.MAX_PARALLEL_COPIES)
            .containsEntry(CustomLogDetails.key("photo-uploads-skipped-for-time"), 2)
    }

    private fun awaitLatch(latch: CountDownLatch) {
        check(latch.await(LATCH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) { "Timed out waiting for the copies" }
    }

    private fun runPhotoNames(brandToken: Token<BRAND>, importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<String> {
        val runPrefix = "${brandToken.id}/${importRunToken.id}/"
        val request = ListObjectsV2Request().withBucketName(BUCKET_NAME).withPrefix(runPrefix)
        return generateSequence(amazonS3.listObjectsV2(request)) { page ->
            page.nextContinuationToken?.let { amazonS3.listObjectsV2(request.withContinuationToken(it)) }
        }
            .flatMap { it.objectSummaries }
            .map { it.key.removePrefix(runPrefix) }
            .toList()
    }

    private fun runPhotoBytes(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        name: String,
    ): ByteArray = amazonS3.getObject(BUCKET_NAME, "${brandToken.id}/${importRunToken.id}/$name").objectContent.readAllBytes()

    private fun copySummary(): Map<String, Any> {
        return TestInfoAppender.takeEntries().single { it.message == COPY_SUMMARY_MESSAGE }.metadata
    }

    private fun uploadedImageCount(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): Long {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, importRunToken).uploadedImageCount
        }
    }

    private fun deadLetter(job: LinesheetMapperExecutionJobHandler.Job) {
        handler.onDeadLettered(
            job = job,
            jobRun = JobRun.abort("exhausted"),
            defaultMetricTags = JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
                jobPriority = JobPriority.NORMAL,
            ),
        )
    }

    private fun assertNoSubmitFailureCounted() {
        MetricAssert.assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue LinesheetMapperFailureMetric.Reason.SUBMIT_FAILED,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue ETSY_LINESHEET,
            )
            .recordedNoMetrics()
    }

    private fun assertSubmitFailure(job: LinesheetMapperExecutionJobHandler.Job, foundStatus: ImportStatus) {
        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(importRunStatus(job.importRunToken)).isEqualTo(ImportStatus.COMPLETE)
        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(0)
        assertThatOnlyFailure(LinesheetMapperFailureMetric.Reason.SUBMIT_FAILED)
        val warning = TestWarningAppender.takeEntries()
            .single { it.metadata[CustomLogDetails.key("bulk-product-import-run-token")] == job.importRunToken.id }
        with(warning) {
            assertThat(message).isEqualTo("Linesheet mapper failure")
            assertThat(metadata)
                .containsEntry(CustomLogDetails.key("reason"), "SUBMIT_FAILED")
                .containsEntry(CustomLogDetails.key("bulk-product-import-run-status"), foundStatus.name)
                .containsEntry(CustomLogDetails.key("linesheet-type"), ETSY_LINESHEET.name)
                .containsEntry(CustomLogDetails.key("document-token"), job.documentToken.id)
                .containsEntry(LogMetadataKeys.BRAND_TOKEN, job.brandToken.id)
        }
    }

    private fun assertWarnedLeftByAnotherDelivery(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>, status: ImportStatus) {
        val warning = TestWarningAppender.takeEntries()
            .single { it.message == "Import run was left as ${status.name} by another delivery of the mapper job" }
        assertThat(warning.metadata)
            .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
            .containsEntry(CustomLogDetails.key("bulk-product-import-run-status"), status.name)
    }

    private fun assertSingleRunLevelFileError(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        expectedMessage: String,
    ) {
        val log = transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session = session,
                importRunToken = importRunToken,
                fileLevelNotesAtRunLevel = false,
            ).single()
        }
        with(log) {
            assertThat(statusMessage).isEqualTo(expectedMessage)
            assertThat(englishStatusMessage).isEqualTo(expectedMessage)
            assertThat(errorCode).isEqualTo(FILE_UNREADABLE)
        }
    }

    private fun runLevelLogCount(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): Int {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
                session = session,
                importRunToken = importRunToken,
                fileLevelNotesAtRunLevel = false,
            ).size
        }
    }

    private fun assertThatOnlyFailure(reason: LinesheetMapperFailureMetric.Reason) {
        MetricAssert.assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue reason,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue ETSY_LINESHEET,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun withFailingRecording(block: () -> Unit) {
        mockkObject(LinesheetMapperFailureMetric)
        try {
            every { LinesheetMapperFailureMetric.increment(*anyVararg()) } throws IllegalStateException("metrics down")
            block()
        } finally {
            unmockkObject(LinesheetMapperFailureMetric)
        }
    }

    private fun handlerUsing(imageFileStore: BrandBulkProductImageFileStore): LinesheetMapperExecutionJobHandler {
        return LinesheetMapperExecutionJobHandler(
            transactor = transactor,
            jobPublisher = jobPublisher,
            stringTranslator = stringTranslator,
            sheetLoggerFactory = sheetLoggerFactory,
            linesheetMapperService = linesheetMapperServiceFake.mock,
            brandBulkProductsFileStore = brandBulkProductsFileStoreFake.mock,
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProviderFake.mock,
            brandBulkProductImageFileStore = imageFileStore,
            photoUploadsCopier = photoUploadsCopier,
            clock = clock,
            llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
        )
    }

    private fun setImportRunStatus(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>, status: ImportStatus) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, importRunToken)
            dbRun.status = status
            session.update(dbRun)
        }
    }

    private fun stubFailedMapping() {
        every {
            linesheetMapperServiceFake.mock.mapLinesheetWithOutcome(
                locale = any(),
                brandName = any(),
                brandToken = any(),
                documentToken = any(),
                configType = any(),
                brandShopCurrency = any(),
            )
        } returns LinesheetMappingOutcome.Failed(LinesheetMapperFailureMetric.Reason.MAPPING_FAILED)
    }

    private fun stubSuccessfulMapping(whileMapping: () -> Unit = {}) {
        every {
            linesheetMapperServiceFake.mock.mapLinesheetWithOutcome(
                locale = any(),
                brandName = any(),
                brandToken = any(),
                documentToken = any(),
                configType = any(),
                brandShopCurrency = any(),
            )
        } answers {
            mappingCount++
            whileMapping()
            LinesheetMappingOutcome.Mapped(listOf())
        }
    }

    private fun seedImportRun(
        status: ImportStatus,
        linesheetType: LinesheetConfigType = ETSY_LINESHEET,
        hasBatchOperation: Boolean = true,
    ): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate()
        val userToken = Token.generate<USER>()

        transactor.callPrimary { session ->
            val batchOperationToken = if (hasBatchOperation) {
                dbBatchOperationFactory.create(session, userToken).token
            } else {
                null
            }
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = batchOperationToken,
                linesheetType = linesheetType,
            )
            dbRun.status = status
            session.update(dbRun)
        }

        return brandToken to runToken
    }

    private fun importRunStatus(importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): ImportStatus {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, importRunToken).status
        }
    }

    private fun buildJob(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        photoUploadDocumentTokens: List<Token<DOCUMENT>> = listOf(),
        classificationType: LinesheetConfigType = ETSY_LINESHEET,
    ): LinesheetMapperExecutionJobHandler.Job {
        return LinesheetMapperExecutionJobHandler.Job(
            userToken = Token.generate(),
            brandToken = brandToken,
            documentId = DOCUMENT_ID,
            documentToken = Token.generate(),
            classificationType = classificationType,
            importRunToken = importRunToken,
            brandCatalogUpdateRequisitionToken = null,
            productCreationSource = null,
            photoUploadDocumentTokens = photoUploadDocumentTokens,
        )
    }
}
