package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE_CODE
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.images.PassPhotoAssignmentPlanner
import com.faire.catalogs.bulk_products.images.PassPhotoPlan
import com.faire.catalogs.bulk_products.images.PhotoAssignmentAudit
import com.faire.catalogs.bulk_products.images.PhotoSheetView
import com.faire.catalogs.bulk_products.images.PhotoSheetViewReader
import com.faire.catalogs.bulk_products.images.UnassignedPhotoReason
import com.faire.catalogs.bulk_products.metrics.BulkImagePassPlanOutcomeMetric
import com.faire.catalogs.bulk_products.metrics.BulkImagePassPlanOutcomeMetric.Outcome
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductsChunkContext
import com.faire.catalogs.bulk_products.service.BrandBulkProductsValidatedSheetChunker
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ChunkerKeyValidator
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.BULK_IMAGE_MATCHER_BEHAVIOURS
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScoper
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender.LogData
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.seedMap
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkImageMatcherBehaviour
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val DOCUMENT_ID = "doc-photo-plan"
private const val PHOTO_PLAN_EVENT = "bulk_product_upload-photo_plan-success"
private const val RUN_TOKEN_LOG_KEY = "bulk-product-import-run-token"
private const val MISSED_ROW_COUNT_LOG_KEY = "missed-row-count"
private const val IDENTIFIER_ROW_NUMBER = IDENTIFIER_ROW_INDEX + 1
private const val FIRST_ROW = IDENTIFIER_ROW_NUMBER + 1
private const val SECOND_ROW = IDENTIFIER_ROW_NUMBER + 2
private const val THIRD_ROW = IDENTIFIER_ROW_NUMBER + 3
private val COLUMNS = listOf(PRODUCT_TOKEN, PRODUCT_NAME, PRODUCT_TYPE, STATUS_V2, SKU, STYLE_CODE)
private val LISTING = setOf("thor-cape.jpg", "batman-cape.jpg")
private val CAPES = listOf(SheetProduct(name = "Thor Cape"), SheetProduct(name = "Batman Cape"))

private object BrandBulkProductsValidatedSheetChunkerPhotoPlanTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<ColumnSetGeneratorProvider>().toInstance(BulkImportSheetTestSupport.columnSetGeneratorProvider())
                        bind<KeyColumnProvider>().toInstance(BulkImportSheetTestSupport.keyColumnProvider())
                        bind<BulkUploaderLocalizedStrings>()
                            .toInstance(BulkImportSheetTestSupport.bulkUploaderLocalizedStrings())
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsValidatedSheetChunkerPhotoPlanTest {
    @MiskTestModule
    private val module = BrandBulkProductsValidatedSheetChunkerPhotoPlanTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var bulkProductsSheetProductChunker: BulkProductsSheetProductChunker

    @Inject
    private lateinit var chunkerKeyValidator: ChunkerKeyValidator

    @Inject
    private lateinit var keyColumnProvider: KeyColumnProvider

    @Inject
    private lateinit var productSheetStore: ProductSheetStore

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var injectedPlanner: PassPhotoAssignmentPlanner

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var peteRecorder: BulkProductUploadPeteRecorder

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val imageFileStore = mockk<BrandBulkProductImageFileStore>()
    private val planner = mockk<PassPhotoAssignmentPlanner>()
    private val listedRuns = mutableListOf<Token<BULK_PRODUCT_IMPORT_RUN>>()
    private val plannedSheetViews = mutableListOf<PhotoSheetView>()
    private val plannedListings = mutableListOf<Set<String>>()

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestErrorAppender.reset()
        TestWarningAppender.reset()
        stubListings(LISTING)
        stubPlans(resolvedPlan(mapOf()))
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(PhotoSheetViewReader)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a brand outside the experiment publishes today's jobs without listing photos or planning`() {
        val context = seedRun()

        val result = chunkAndPublish(chunker(context, experimentEnabled = false), context, CAPES)

        assertThat(result).isEqualTo(JobRun.done())
        val jobs = publishedJobs()
        assertThat(jobs).hasSize(2)
        for (job in jobs) {
            assertThat(gson.toJson(job)).isEqualTo(gson.toJson(todaysExpressJob(job))).doesNotContain("assigned_images")
        }
        assertThat(listedRuns).isEmpty()
        assertThat(plannedListings).isEmpty()
        assertThat(auditOf(context)).isNull()
        assertThat(TestErrorAppender.takeEntries()).isEmpty()
        assertThat(passPhotoWarnings(context)).isEmpty()
        assertThatNoPlanOutcomeRecorded()
    }

    @Test
    fun `a validation only run publishes jobs without photos and never lists or plans`() {
        val context = seedRun(type = VALIDATION_ONLY)

        chunkAndPublish(chunker(context), context, CAPES)

        assertThat(publishedJobs().map { it.assignedImages }).containsExactly(null, null)
        assertThat(listedRuns).isEmpty()
        assertThat(plannedListings).isEmpty()
        assertThat(auditOf(context)).isNull()
        assertThatNoPlanOutcomeRecorded()
    }

    @Test
    fun `an upload with no photos skips the planner and publishes jobs without photos`() {
        val context = seedRun()
        stubListings(setOf())

        chunkAndPublish(chunker(context), context, CAPES)

        assertThat(publishedJobs().map { it.assignedImages }).containsExactly(null, null)
        assertThat(plannedListings).isEmpty()
        assertThat(auditOf(context)).isNull()
        assertThatOnlyPlanOutcome(Outcome.NO_PHOTOS)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `publishes each product its planned photos and saves the audit once before the batch items`() {
        val context = seedRun()
        val thorPhoto = assignedImage("thor-cape.jpg", FIRST_ROW)
        val plan = resolvedPlan(mapOf(FIRST_ROW to listOf(thorPhoto), SECOND_ROW to listOf()))
        stubPlans(plan)
        val batchItemCountsAtAuditSave = mutableListOf<Int>()
        val recordingSheetStore = spyk(productSheetStore) {
            every { saveAssignmentAudit(any(), any(), any()) } answers {
                batchItemCountsAtAuditSave += batchItemCount(context)
                callOriginal()
            }
        }

        val result = chunkAndPublish(chunker(context, productSheetStore = recordingSheetStore), context, CAPES)

        assertThat(result).isEqualTo(JobRun.done())
        val jobsByFirstRow = publishedJobs().associateBy { it.chunkMetadata.rowNumbers.first() }
        assertThat(jobsByFirstRow.getValue(FIRST_ROW).assignedImages).containsExactly(thorPhoto)
        assertThat(jobsByFirstRow.getValue(SECOND_ROW).assignedImages).isNotNull().isEmpty()
        assertThat(plannedListings).containsExactly(LISTING)
        assertThat(plannedSheetViews.single().products.map { it.firstRowNumber to it.name })
            .containsExactly(FIRST_ROW to "Thor Cape", SECOND_ROW to "Batman Cape")
        assertThat(auditOf(context)).isEqualTo(plan.audit)
        assertThat(batchItemCountsAtAuditSave).containsExactly(0)
        assertThat(batchItemCount(context)).isEqualTo(2)
        assertThat(listedRuns).containsExactly(context.runToken)
        assertThat(TestErrorAppender.takeEntries()).isEmpty()
        assertThat(passPhotoWarnings(context)).isEmpty()
        assertThatOnlyPlanOutcome(Outcome.PLANNED)
    }

    @Test
    fun `each pass lists the photos afresh and writes its own audit`() {
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            productArea = ProductArea.BULK_PRODUCT_UPLOAD.name,
            eventKey = PHOTO_PLAN_EVENT,
            parameters = listOf(),
        )
        val firstPass = seedRun()
        val firstListing = setOf("thor-cape.jpg")
        val secondListing = setOf("thor-cape.jpg", "batman-cape.jpg")
        val firstPlan = resolvedPlan(
            mapOf(FIRST_ROW to listOf(assignedImage("thor-cape.jpg", FIRST_ROW)), SECOND_ROW to listOf()),
        )
        val secondPlan = resolvedPlan(
            mapOf(FIRST_ROW to listOf(), SECOND_ROW to listOf(assignedImage("batman-cape.jpg", SECOND_ROW))),
        )
        stubListings(firstListing, secondListing)
        stubPlans(firstPlan, secondPlan)
        actionScoper.with(firstPass.localeKey.seedMap()) {
            chunkAndPublish(chunker(firstPass, bulkProductUploadPeteRecorder = peteRecorder), firstPass, CAPES)
        }
        eventRecorder.pollForEventRecord(pollPeriodInMillis = 5_000) {
            it.eventKey == PHOTO_PLAN_EVENT && it.parameters?.getOrNull(1) == firstPass.runToken.id
        }
        jobPublisher.clearJobs<ExpressQueueProductGroupImportJob>()
        val secondPass = startNextPass(firstPass)

        actionScoper.with(secondPass.localeKey.seedMap()) {
            chunkAndPublish(chunker(secondPass, bulkProductUploadPeteRecorder = peteRecorder), secondPass, CAPES)
        }

        assertThat(auditOf(firstPass)).isEqualTo(firstPlan.audit)
        assertThat(auditOf(secondPass)).isEqualTo(secondPlan.audit)
        val jobsByFirstRow = publishedJobs().associateBy { it.chunkMetadata.rowNumbers.first() }
        assertThat(jobsByFirstRow.getValue(SECOND_ROW).assignedImages)
            .containsExactly(assignedImage("batman-cape.jpg", SECOND_ROW))
        assertThat(jobsByFirstRow.getValue(FIRST_ROW).assignedImages).isNotNull().isEmpty()
        assertThat(listedRuns).containsExactly(firstPass.runToken, firstPass.runToken)
        eventRecorder.pollForEventRecord(pollPeriodInMillis = 5_000) {
            it.eventKey == PHOTO_PLAN_EVENT && it.parameters?.lastOrNull() == secondPass.batchOperationToken.id
        }
        val commonParameters = listOf(firstPass.brandToken.id, firstPass.runToken.id, COMMIT.name)
        val photoPlanParameters = eventRecorder.allRecordedEvents()
            .filter { it.eventKey == PHOTO_PLAN_EVENT && it.parameters?.getOrNull(1) == firstPass.runToken.id }
            .map { it.parameters }
        assertThat(photoPlanParameters).containsExactlyInAnyOrder(
            commonParameters + listOf("1", "0", "", "0", "", firstPass.batchOperationToken.id),
            commonParameters + listOf("2", "0", "", "0", "", secondPass.batchOperationToken.id),
        )
        assertThat(plannedListings).containsExactly(firstListing, secondListing)
    }

    @Test
    fun `a pass whose jobs were already published neither lists nor plans again`() {
        val context = seedRun()
        chunkAndPublish(chunker(context), context, CAPES)
        jobPublisher.clearJobs<ExpressQueueProductGroupImportJob>()

        chunkAndPublish(chunker(context), context, CAPES)

        assertThat(publishedJobs()).isEmpty()
        assertThat(listedRuns).hasSize(1)
        assertThat(plannedListings).hasSize(1)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a planner that fails leaves every job without photos and logs one warning with the run token`() {
        val context = seedRun()
        stubPlans(PassPhotoPlan.Failed)

        val result = chunkAndPublish(chunker(context), context, CAPES)

        assertThatEveryJobRunsTodaysMatchingAfterOneWarning(result, context)
        assertThatOnlyPlanOutcome(Outcome.PLANNER_FAILED)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a photo listing that throws leaves every job without photos and still splits the file`() {
        val context = seedRun()
        every { imageFileStore.getImageKeys(any(), any()) } throws RuntimeException("listing failed")

        val result = chunkAndPublish(chunker(context), context, CAPES)

        assertThatEveryJobRunsTodaysMatchingAfterOneWarning(result, context)
        assertThat(plannedListings).isEmpty()
        assertThatOnlyPlanOutcome(Outcome.PLANNING_THREW)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a sheet reader that throws leaves every job without photos and still splits the file`() {
        val context = seedRun()
        mockkObject(PhotoSheetViewReader)
        every { PhotoSheetViewReader.read(any(), any(), any()) } throws IllegalStateException("reader failed")

        val result = chunkAndPublish(chunker(context), context, CAPES)

        assertThatEveryJobRunsTodaysMatchingAfterOneWarning(result, context)
        assertThat(plannedListings).isEmpty()
        assertThatOnlyPlanOutcome(Outcome.PLANNING_THREW)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `an audit save that throws leaves every job without photos and still splits the file`() {
        val context = seedRun()
        val failingSheetStore = spyk(productSheetStore) {
            every { saveAssignmentAudit(any(), any(), any()) } throws RuntimeException("save failed")
        }
        stubPlans(
            resolvedPlan(mapOf(FIRST_ROW to listOf(assignedImage("thor-cape.jpg", FIRST_ROW)), SECOND_ROW to listOf())),
        )

        val result = chunkAndPublish(chunker(context, productSheetStore = failingSheetStore), context, CAPES)

        assertThatEveryJobRunsTodaysMatchingAfterOneWarning(result, context)
        assertThatOnlyPlanOutcome(Outcome.PLANNING_THREW)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a plan that misses one job's first row leaves every job of the pass to today's matching and saves no audit`() {
        val context = seedRun()
        stubPlans(resolvedPlan(mapOf(FIRST_ROW to listOf(assignedImage("thor-cape.jpg", FIRST_ROW)))))

        val result = chunkAndPublish(chunker(context), context, CAPES)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(publishedJobs().map { it.assignedImages }).containsExactly(null, null)
        assertThat(passPhotoWarnings(context).single().metadata).containsEntry(MISSED_ROW_COUNT_LOG_KEY, 1)
        assertThat(auditOf(context)).isNull()
        assertThatOnlyPlanOutcome(Outcome.PLAN_MISSED_JOBS)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a lookup that throws for one job leaves every job of the pass to today's matching and saves no audit`() {
        val context = seedRun()
        val plan = mockk<PassPhotoPlan.Resolved> {
            every { audit } returns PhotoAssignmentAudit()
            every { assignedImagesOf(FIRST_ROW) } returns listOf(assignedImage("thor-cape.jpg", FIRST_ROW))
            every { assignedImagesOf(SECOND_ROW) } throws IllegalStateException("lookup failed")
        }
        stubPlans(plan)

        val result = chunkAndPublish(chunker(context), context, CAPES)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(publishedJobs().map { it.assignedImages }).containsExactly(null, null)
        assertThat(passPhotoWarnings(context).single().metadata).containsEntry(MISSED_ROW_COUNT_LOG_KEY, 1)
        assertThat(auditOf(context)).isNull()
        assertThatOnlyPlanOutcome(Outcome.PLAN_MISSED_JOBS)
    }

    @Test
    fun `standard queue jobs carry the plan's photos for an experiment brand`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD, 0)
        val context = seedRun()
        val thorPhoto = assignedImage("thor-cape.jpg", FIRST_ROW)
        val plan = resolvedPlan(mapOf(FIRST_ROW to listOf(thorPhoto), SECOND_ROW to listOf()))
        stubPlans(plan)

        chunkAndPublish(chunker(context), context, CAPES)

        val jobs = jobPublisher.publishedJobs<ProductGroupImportJob>()
        assertThat(jobs).hasSize(2)
        assertThat(publishedJobs()).isEmpty()
        assertThat(jobs.map { it.assignedImages })
            .isEqualTo(jobs.map { plan.assignedImagesOf(it.chunkMetadata.rowNumbers.first()) })
            .contains(listOf(thorPhoto))
    }

    @Test
    fun `standard queue jobs of a brand outside the experiment are today's jobs`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD, 0)
        val context = seedRun()

        chunkAndPublish(chunker(context, experimentEnabled = false), context, CAPES)

        assertThatNoPlanOutcomeRecorded()
        val jobs = jobPublisher.publishedJobs<ProductGroupImportJob>()
        assertThat(jobs).hasSize(2)
        for (job in jobs) {
            assertThat(gson.toJson(job)).isEqualTo(gson.toJson(todaysStandardJob(job))).doesNotContain("assigned_images")
        }
        assertThat(listedRuns).isEmpty()
        assertThat(plannedListings).isEmpty()
    }

    @Test
    fun `the planner sees the chunker's products by first row and name, even when two products share a name`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728, true)
        val context = seedRun()
        stubListings(setOf("cup.jpg", "mug.jpg"))
        val products = listOf(
            SheetProduct(name = "Mug", productToken = Token.generate<PRODUCT>().id),
            SheetProduct(name = "Cup"),
            SheetProduct(name = "Mug"),
        )
        val recording = recordingInjectedPlanner()

        chunkAndPublish(chunker(context, planner = recording.planner), context, products)

        val jobs = publishedJobs().sortedBy { it.chunkMetadata.rowNumbers.first() }
        val plan = recording.plans.single() as PassPhotoPlan.Resolved
        assertThat(jobs.map { it.chunkMetadata.rowNumbers.first() })
            .containsExactly(FIRST_ROW, SECOND_ROW, THIRD_ROW)
            .containsExactlyInAnyOrderElementsOf(plan.assignedImagesByRowNumber.keys)
        assertThat(recording.sheetViews.single().products.map { it.firstRowNumber to it.name })
            .containsExactly(FIRST_ROW to "Mug", SECOND_ROW to "Cup", THIRD_ROW to "Mug")
        assertThat(listOf(jobs[1], jobs[2]).map { it.chunkMetadata.chunkKey }).containsExactly("Cup", "Mug")
        assertThat(jobs.map { job -> job.assignedImages?.map { it.key } })
            .containsExactly(listOf(), listOf("cup.jpg"), listOf())
        assertThat(jobs.map { it.assignedImages }).isEqualTo(jobs.map { plan.assignedImagesOf(it.chunkMetadata.rowNumbers.first()) })
    }

    @Test
    fun `a chunk the key validator drops gets no photo and no job`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728, true)
        val context = seedRun()
        stubListings(setOf("cup.jpg", "mug.jpg"))
        val products = listOf(SheetProduct(name = "Mug"), SheetProduct(name = "Cup"), SheetProduct(name = "Mug"))
        val recording = recordingInjectedPlanner()

        chunkAndPublish(chunker(context, planner = recording.planner), context, products)

        val job = publishedJobs().single()
        assertThat(job.chunkMetadata.rowNumbers).containsExactly(SECOND_ROW)
        assertThat(job.assignedImages?.map { it.key }).containsExactly("cup.jpg")
        assertThat(recording.sheetViews.single().products.map { it.firstRowNumber }).containsExactly(SECOND_ROW)
        val audit = (recording.plans.single() as PassPhotoPlan.Resolved).audit
        assertThat(audit.unassignedImages).containsExactly(
            PhotoAssignmentAudit.UnassignedImage("mug.jpg", UnassignedPhotoReason.NO_CANDIDATE.name, candidateCount = 0),
        )
        assertThat(auditOf(context)).isEqualTo(audit)
    }

    @Test
    fun `numeric and padded sku cells reach the planner as the sheet shows them`() {
        val context = seedRun()
        stubListings(setOf("00123.jpg", "4567.jpg"))
        val products = listOf(
            SheetProduct(name = "Mug", sku = "00123"),
            SheetProduct(name = "Cup", sku = "4567", skuType = CellType.Integer),
        )
        val recording = recordingInjectedPlanner()

        chunkAndPublish(chunker(context, planner = recording.planner), context, products)

        assertThat(recording.sheetViews.single().products.map { product -> product.rows.map { it.sku } })
            .containsExactly(listOf("00123"), listOf("4567"))
        val plan = recording.plans.single()
        assertThat(publishedJobs().map { it.assignedImages })
            .isEqualTo(publishedJobs().map { plan.assignedImagesOf(it.chunkMetadata.rowNumbers.first()) })
    }

    @Test
    fun `photos named after two N41 styles that share a base code go each to its own product`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(
            BULK_IMAGE_MATCHER_BEHAVIOURS,
            mapOf(
                BulkImageMatcher.STYLE_CODE.name to BulkImageMatcherBehaviour(
                    delivery = Delivery.ATTACH,
                    statusBehaviour = StatusBehaviour.KEEP_TEMPLATE,
                ),
            ),
        )
        val context = seedRun()
        stubListings(setOf("ZZ1006.jpg", "ZZ1006-VR.jpg"))
        val products = listOf(
            SheetProduct(name = "Linen Shirt", sku = "ZZ1006-Natural", styleCode = "ZZ1006"),
            SheetProduct(name = "Linen Shirt 2", sku = "ZZ1006-VR-Natural", styleCode = "ZZ1006-VR"),
        )
        val recording = recordingInjectedPlanner()

        chunkAndPublish(chunker(context, planner = recording.planner), context, products)

        val jobsByFirstRow = publishedJobs().associateBy { it.chunkMetadata.rowNumbers.first() }
        assertThat(jobsByFirstRow.getValue(FIRST_ROW).assignedImages?.map { it.key }).containsExactly("ZZ1006.jpg")
        assertThat(jobsByFirstRow.getValue(SECOND_ROW).assignedImages?.map { it.key }).containsExactly("ZZ1006-VR.jpg")
    }

    @Test
    fun `a colourway photo and a suffixed photo of N41 styles that share a base code go to the style they name`() {
        val products = listOf(
            SheetProduct(name = "Linen Shirt", sku = "ZZ1006-Natural", styleCode = "ZZ1006"),
            SheetProduct(name = "Linen Shirt 2", sku = "ZZ1006-VR-Natural", styleCode = "ZZ1006-VR"),
        )

        chunkWithEveryMatcherAttaching(products, setOf("ZZ1006-VR-Natural.jpg", "ZZ1006-VR.jpg", "ZZ1006_front.jpg"))

        val photosByFirstRow = publishedPhotoKeysByFirstRow()
        assertThat(photosByFirstRow.getValue(FIRST_ROW)).containsExactly("ZZ1006_front.jpg")
        assertThat(photosByFirstRow.getValue(SECOND_ROW))
            .containsExactlyInAnyOrder("ZZ1006-VR-Natural.jpg", "ZZ1006-VR.jpg")
    }

    @Test
    fun `a photo named after an N41 style goes to that style over a shorter style it starts with`() {
        val products = listOf(
            SheetProduct(name = "Denim Jacket", sku = "AA9999-Blue", styleCode = "AA9999"),
            SheetProduct(name = "Denim Jacket 2", sku = "AA9999-7-Blue", styleCode = "AA9999-7"),
        )

        chunkWithEveryMatcherAttaching(products, setOf("AA9999-7.jpg"))

        assertThat(publishedPhotoKeysByFirstRow())
            .isEqualTo(mapOf(FIRST_ROW to listOf(), SECOND_ROW to listOf("AA9999-7.jpg")))
    }

    @Test
    fun `a photo named after an N41 style two products share goes to neither product`() {
        val products = listOf(
            SheetProduct(name = "Wool Scarf", sku = "ZZ2000-Navy", styleCode = "ZZ2000"),
            SheetProduct(name = "Wool Hat", sku = "ZZ2000-Red", styleCode = "ZZ2000"),
        )

        val recording = chunkWithEveryMatcherAttaching(products, setOf("ZZ2000.jpg"))

        assertThat(publishedPhotoKeysByFirstRow()).isEqualTo(mapOf(FIRST_ROW to listOf<String>(), SECOND_ROW to listOf()))
        val audit = (recording.plans.single() as PassPhotoPlan.Resolved).audit
        assertThat(audit.unassignedImages).containsExactly(
            PhotoAssignmentAudit.UnassignedImage(
                key = "ZZ2000.jpg",
                reason = UnassignedPhotoReason.AMBIGUOUS.name,
                candidateCount = 2,
            ),
        )
    }

    private fun chunkWithEveryMatcherAttaching(products: List<SheetProduct>, listing: Set<String>): PlannerRecording {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(
            BULK_IMAGE_MATCHER_BEHAVIOURS,
            BulkImageMatcher.entries.associate { matcher ->
                matcher.name to BulkImageMatcherBehaviour(
                    delivery = Delivery.ATTACH,
                    statusBehaviour = StatusBehaviour.KEEP_TEMPLATE,
                )
            },
        )
        val context = seedRun()
        stubListings(listing)
        val recording = recordingInjectedPlanner()
        chunkAndPublish(chunker(context, planner = recording.planner), context, products)
        return recording
    }

    private fun publishedPhotoKeysByFirstRow(): Map<Int, List<String>?> {
        return publishedJobs().associate { job ->
            job.chunkMetadata.rowNumbers.first() to job.assignedImages?.filter { it.slot == AssignedImage.PRODUCT_SLOT }?.map { it.key }
        }
    }

    private fun assertThatEveryJobRunsTodaysMatchingAfterOneWarning(
        result: JobRun,
        context: BrandBulkProductsChunkContext,
    ) {
        assertThat(result).isEqualTo(JobRun.done())
        assertThat(publishedJobs().map { it.assignedImages }).containsExactly(null, null)
        assertThat(auditOf(context)).isNull()
        assertThat(passPhotoWarnings(context)).hasSize(1)
        assertThat(TestErrorAppender.takeEntries()).isEmpty()
    }

    private fun assertThatOnlyPlanOutcome(outcome: Outcome) {
        MetricAssert.assertThatMetric(BulkImagePassPlanOutcomeMetric)
            .withLabels(BulkImagePassPlanOutcomeMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun assertThatNoPlanOutcomeRecorded() {
        MetricAssert.assertThatMetric(BulkImagePassPlanOutcomeMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun batchItemCount(context: BrandBulkProductsChunkContext): Int {
        return transactor.callPrimaryReadOnly { session ->
            BatchOperationItemQueries.countPendingItemsByOperationToken(session, null, context.batchOperationToken)
        }
    }

    private fun passPhotoWarnings(context: BrandBulkProductsChunkContext): List<LogData> {
        return TestWarningAppender.takeEntries().filter { it.metadata[RUN_TOKEN_LOG_KEY] == context.runToken.id }
    }

    private fun stubListings(vararg listings: Set<String>) {
        every { imageFileStore.getImageKeys(any(), any()) } answers {
            listedRuns += secondArg<Token<BULK_PRODUCT_IMPORT_RUN>>()
            listings[minOf(listedRuns.size, listings.size) - 1]
        }
    }

    private fun stubPlans(vararg plans: PassPhotoPlan) {
        every { planner.plan(any(), any(), any()) } answers {
            plannedSheetViews += secondArg<PhotoSheetView>()
            plannedListings += thirdArg<Set<String>>()
            plans[minOf(plannedListings.size, plans.size) - 1]
        }
    }

    private fun recordingInjectedPlanner(): PlannerRecording {
        val sheetViews = mutableListOf<PhotoSheetView>()
        val plans = mutableListOf<PassPhotoPlan>()
        val recordingPlanner = spyk(injectedPlanner) {
            every { plan(any(), capture(sheetViews), any()) } answers {
                val plan = callOriginal()
                plans += plan
                plan
            }
        }
        return PlannerRecording(recordingPlanner, sheetViews, plans)
    }

    private fun chunker(
        context: BrandBulkProductsChunkContext,
        experimentEnabled: Boolean = true,
        planner: PassPhotoAssignmentPlanner = this.planner,
        productSheetStore: ProductSheetStore = this.productSheetStore,
        bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder = mockk(relaxed = true),
    ): BrandBulkProductsValidatedSheetChunker {
        return BrandBulkProductsValidatedSheetChunker(
            transactor = transactor,
            bulkProductsSheetProductChunker = bulkProductsSheetProductChunker,
            chunkerKeyValidator = chunkerKeyValidator,
            jobPublisher = jobPublisher,
            bulkProductImportStateTransitioner = mockk(relaxed = true),
            dbBatchOperationFactory = dbBatchOperationFactory,
            productSheetStore = productSheetStore,
            settings = settings,
            llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(
                context.brandToken,
                experimentEnabled,
            ),
            brandBulkProductImageFileStore = imageFileStore,
            passPhotoAssignmentPlanner = planner,
            keyColumnProvider = keyColumnProvider,
            bulkProductUploadPeteRecorder = bulkProductUploadPeteRecorder,
        )
    }

    private fun chunkAndPublish(
        chunker: BrandBulkProductsValidatedSheetChunker,
        context: BrandBulkProductsChunkContext,
        products: List<SheetProduct>,
    ): JobRun {
        val identifierRow = UnvalidatedRow(
            rowNumber = IDENTIFIER_ROW_NUMBER,
            cells = COLUMNS.mapIndexed { index, column -> cell(index, column.value) },
        )
        val headerRows = (1 until IDENTIFIER_ROW_NUMBER).map { UnvalidatedRow(rowNumber = it, cells = listOf()) }
        val productRows = products.mapIndexed { index, product ->
            UnvalidatedRow(rowNumber = IDENTIFIER_ROW_NUMBER + index + 1, cells = product.cells())
        }

        return chunker.chunkAndPublish(
            context = context,
            unvalidatedProductSheet = UnvalidatedSheet(name = "Products", rows = headerRows + identifierRow + productRows),
            identifierRow = identifierRow,
            importLogger = RecordingImportLogger(),
        )
    }

    private fun publishedJobs(): List<ExpressQueueProductGroupImportJob> {
        return jobPublisher.publishedJobs<ExpressQueueProductGroupImportJob>()
    }

    private fun todaysExpressJob(job: ExpressQueueProductGroupImportJob): ExpressQueueProductGroupImportJob {
        return ExpressQueueProductGroupImportJob(
            brandToken = job.brandToken,
            runToken = job.runToken,
            importRunId = job.importRunId,
            importType = job.importType,
            documentId = job.documentId,
            localeKey = job.localeKey,
            submittedByUserToken = job.submittedByUserToken,
            batchOperationToken = job.batchOperationToken,
            productCsvByteRange = job.productCsvByteRange,
            chunkMetadata = job.chunkMetadata,
            productCreationSource = job.productCreationSource,
        )
    }

    private fun todaysStandardJob(job: ProductGroupImportJob): ProductGroupImportJob {
        return ProductGroupImportJob(
            brandToken = job.brandToken,
            runToken = job.runToken,
            importRunId = job.importRunId,
            importType = job.importType,
            documentId = job.documentId,
            localeKey = job.localeKey,
            submittedByUserToken = job.submittedByUserToken,
            batchOperationToken = job.batchOperationToken,
            productCsvByteRange = job.productCsvByteRange,
            chunkMetadata = job.chunkMetadata,
            productCreationSource = job.productCreationSource,
        )
    }

    private fun auditOf(context: BrandBulkProductsChunkContext): PhotoAssignmentAudit? {
        return productSheetStore.getAssignmentAudit(DOCUMENT_ID, context.batchOperationToken)
    }

    private fun resolvedPlan(assignedImagesByRowNumber: Map<Int, List<AssignedImage>>): PassPhotoPlan.Resolved {
        return PassPhotoPlan.Resolved(
            assignedImagesByRowNumber = assignedImagesByRowNumber,
            audit = PhotoAssignmentAudit(assignedImagesByRowNumber = assignedImagesByRowNumber.filterValues { it.isNotEmpty() }),
            unassigned = listOf(),
        )
    }

    private fun assignedImage(key: String, rowNumber: Int): AssignedImage {
        return AssignedImage(
            key = key,
            rowNumber = rowNumber,
            slot = AssignedImage.PRODUCT_SLOT,
            matcherName = "SKU",
            stayDraft = false,
        )
    }

    private fun startNextPass(context: BrandBulkProductsChunkContext): BrandBulkProductsChunkContext {
        val nextBatchOperationToken = transactor.callPrimary { session ->
            val dbBatchOperation = dbBatchOperationFactory.create(session, checkNotNull(context.submittedByUserToken))
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, context.importRunId)
            dbRun.batchOperationToken = dbBatchOperation.token
            session.update(dbRun)
            dbBatchOperation.token
        }
        return context.copy(batchOperationToken = nextBatchOperationToken)
    }

    private fun seedRun(type: ImportType = BULK_UPLOADER): BrandBulkProductsChunkContext {
        val brandToken = brandBuilderProvider.get().build().token
        return transactor.callPrimary { session ->
            val ownerUserToken = checkNotNull(BrandQueries.findByToken(session, brandToken).ownerUserToken)
            val dbBatchOperation = dbBatchOperationFactory.create(session, ownerUserToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate<BULK_PRODUCT_IMPORT_RUN>(),
                documentId = DOCUMENT_ID,
                brandToken = brandToken,
                userToken = ownerUserToken,
                type = type,
                batchOperationToken = dbBatchOperation.token,
                mode = COMMIT,
            )
            BrandBulkProductsChunkContext(
                importRunId = dbRun.id,
                documentId = DOCUMENT_ID,
                importType = type,
                passMode = COMMIT,
                brandToken = brandToken,
                runToken = dbRun.token,
                batchOperationToken = dbBatchOperation.token,
                localeKey = LocaleKey.ENGLISH,
                submittedByUserToken = ownerUserToken,
                productCreationSource = null,
            )
        }
    }
}

private class PlannerRecording(
    val planner: PassPhotoAssignmentPlanner,
    val sheetViews: List<PhotoSheetView>,
    val plans: List<PassPhotoPlan>,
)

private class SheetProduct(
    val name: String,
    val productToken: String? = null,
    val sku: String? = null,
    val skuType: CellType = CellType.String,
    val styleCode: String? = null,
) {
    fun cells(): List<UnvalidatedCell> {
        return listOfNotNull(
            productToken?.let { cell(COLUMNS.indexOf(PRODUCT_TOKEN), it) },
            cell(COLUMNS.indexOf(PRODUCT_NAME), name),
            cell(COLUMNS.indexOf(PRODUCT_TYPE), "Blanket"),
            cell(COLUMNS.indexOf(STATUS_V2), "Draft"),
            sku?.let { UnvalidatedCell(columnIndex = COLUMNS.indexOf(SKU), type = skuType, value = it) },
            styleCode?.let { cell(COLUMNS.indexOf(STYLE_CODE), it) },
        )
    }
}

private fun cell(columnIndex: Int, value: String): UnvalidatedCell {
    return UnvalidatedCell(columnIndex = columnIndex, type = CellType.String, value = value)
}
