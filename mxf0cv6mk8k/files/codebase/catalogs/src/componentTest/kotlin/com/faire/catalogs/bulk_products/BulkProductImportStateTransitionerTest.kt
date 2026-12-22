package com.faire.catalogs.bulk_products

import com.faire.brand.FakeInternalBrandStateClientModule
import com.faire.brand.FakeInternalBrandStateServiceApi
import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brand.InternalBrandStateClient
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionClientModule
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionServiceApi
import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.AGENT
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.CALLER
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.MODE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.OUTCOME
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Labels.REQUISITION_TYPE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.CLEAN
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.FILE_INVALID
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Outcome.ROW_ERRORS
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.RequisitionType.NONE
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.RequisitionType.UPDATE_EXISTING_PRODUCTS
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassTimeToCleanMetric
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportPassMetricsRecorder
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.external.DbBatchOperationItem
import com.faire.internal_service.FakeInternalAdminServiceApi
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.KSessionCall
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.admin.AdminComment
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition
import com.faire.proto.data.Brand
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRun.Mode.MODE_UNKNOWN
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.users.AdminUserCommentCreator
import com.faire.users.FakeInternalUserIdentityClientModule
import com.faire.users.FakeInternalUserIdentityServiceApi
import com.faire.users.InternalUserIdentityClient
import com.faire.webserver.websocket.ConnectedClientsRouter
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

private const val FIRST_DOCUMENT_ID = "doc-first"
private const val ERROR_MESSAGE = "name too long"

private object BulkProductImportStateTransitionerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
        install(FakeInternalBulkImportExportEmailClientModule)
        install(FakeInternalBrandStateClientModule)
        install(FakeInternalUserIdentityClientModule)
        install(FakeInternalBrandCatalogUpdateRequisitionClientModule)

        bind<InternalBulkImportExportEmailClient>()
        bind<InternalBrandStateClient>()
        bind<InternalUserIdentityClient>()
        bind<InternalBrandCatalogUpdateRequisitionClient>()
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportStateTransitionerTest {
    @MiskTestModule
    private val module = BulkProductImportStateTransitionerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var dbBatchOperationItemFactory: DbBatchOperationItem.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider

    @Inject
    private lateinit var internalBulkImportExportEmailClient: InternalBulkImportExportEmailClient

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    @Inject
    private lateinit var internalBrandStateClient: InternalBrandStateClient

    @Inject
    private lateinit var internalBrandStateServiceApi: FakeInternalBrandStateServiceApi

    @Inject
    private lateinit var internalUserIdentityClient: InternalUserIdentityClient

    @Inject
    private lateinit var internalUserIdentityServiceApi: FakeInternalUserIdentityServiceApi

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionServiceApi: FakeInternalBrandCatalogUpdateRequisitionServiceApi

    @Inject
    private lateinit var adminUserCommentCreator: AdminUserCommentCreator

    @Inject
    private lateinit var internalAdminServiceApi: FakeInternalAdminServiceApi

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val connectedClientsRouter: ConnectedClientsRouter = mockk(relaxed = true)
    private val brandBulkProductService: BrandBulkProductService = mockk(relaxed = true)

    @BeforeEach
    fun stubRunDetails() {
        every { brandBulkProductService.getBulkProductImportRunDetails(any(), any()) } returns
            BulkProductImportRunDetails(
                runOverview = BulkProductImportRunOverview(fileIsInvalid = false, productsWithErrorsCount = 0L),
            )
    }

    private val transitioner by lazy { buildTransitioner(transactor) }

    private fun buildTransitioner(transactor: Transactor): BulkProductImportStateTransitioner {
        return BulkProductImportStateTransitioner(
            connectedClientsRouter = connectedClientsRouter,
            internalBulkImportExportEmailClient = internalBulkImportExportEmailClient,
            transactor = transactor,
            clock = clock,
            dbBatchOperationItemFactory = dbBatchOperationItemFactory,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            jobPublisher = jobPublisher,
            adminUserCommentCreator = adminUserCommentCreator,
            internalUserIdentityClient = internalUserIdentityClient,
            brandBulkProductService = brandBulkProductService,
            internalBrandStateClient = internalBrandStateClient,
            bulkProductImportPassMetricsRecorder = metricsRecorder(),
        )
    }

    private fun metricsRecorder(): BulkProductImportPassMetricsRecorder = BulkProductImportPassMetricsRecorder(
        transactor = transactor,
        clock = clock,
        internalUserIdentityClient = internalUserIdentityClient,
        internalBrandCatalogUpdateRequisitionClient = internalBrandCatalogUpdateRequisitionClient,
    )

    private fun seedImportRunSubmittedBy(
        submitterIsEmployee: Boolean,
        mode: Mode? = null,
        brandState: Brand.State = Brand.State.NEW,
        status: ImportStatus = PENDING,
    ): SeededRun {
        val brandToken = Token.generate<BRAND>()
        val submitterToken = Token.generate<USER>()
        internalUserIdentityServiceApi.setEmployeeStatus(submitterToken, submitterIsEmployee)
        internalBrandStateServiceApi.setBrandState(brandToken, brandState)

        val runId = transactor.callPrimary { session ->
            val dbBatchOperation = dbBatchOperationFactory.create(session, submitterToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate(),
                documentId = "test-doc",
                brandToken = brandToken,
                userToken = submitterToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperation.token,
                mode = mode,
            )
            dbRun.status = status
            session.update(dbRun)
            dbRun.id
        }

        return SeededRun(brandToken = brandToken, submitterToken = submitterToken, runId = runId)
    }

    private fun actionDescriptionsForBulkProductUploadComments(brandToken: Token<BRAND>): List<String?> {
        return internalAdminServiceApi.getAdminComments(brandToken)
            .filter { it.reason == AdminComment.Reason.BULK_PRODUCT_UPLOAD }
            .map { it.actionDescription }
    }

    private fun runToken(importRunId: Id<DbCatalogsBulkProductImportRun>): Token<BULK_PRODUCT_IMPORT_RUN> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, importRunId).token
        }
    }

    @Test
    fun `markImportRunAsSuccess emails the brand and creates no admin comment when the submitter is not an employee`() {
        val seeded = seedImportRunSubmittedBy(submitterIsEmployee = false)

        transitioner.markImportRunAsSuccess(seeded.runId, currentBatchOperationToken(seeded.runId))

        assertBulkUploadCompleteEmailSentFor(seeded)
        assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken)).isEmpty()
    }

    @Test
    fun `markImportRunAsSuccess emails the submitter and creates an admin comment when an admin submits the run`() {
        val seeded = seedImportRunSubmittedBy(submitterIsEmployee = true)

        transitioner.markImportRunAsSuccess(seeded.runId, currentBatchOperationToken(seeded.runId))

        assertBulkUploadCompleteEmailSentFor(seeded)
        assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken))
            .containsExactly("Bulk Upload Product XLSX for Brand")
    }

    @Test
    fun `markImportRunAsSuccess emails the submitter and creates an admin comment when a maker editor submits the run`() {
        val seeded = seedImportRunSubmittedBy(submitterIsEmployee = true)

        transitioner.markImportRunAsSuccess(seeded.runId, currentBatchOperationToken(seeded.runId))

        assertBulkUploadCompleteEmailSentFor(seeded)
        assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken)).hasSize(1)
    }

    @Test
    fun `markImportRunAsSuccess moves a self serve brand whose file had problems to assisted upload`() {
        val seeded = seedImportRunSubmittedBy(
            submitterIsEmployee = false,
            mode = COMMIT,
            brandState = Brand.State.SELF_SERVE_PRODUCT_UPLOAD,
        )
        every { brandBulkProductService.getBulkProductImportRunDetails(any(), any()) } returns
            BulkProductImportRunDetails(
                runOverview = BulkProductImportRunOverview(fileIsInvalid = false, productsWithErrorsCount = 1L),
            )

        transitioner.markImportRunAsSuccess(seeded.runId, currentBatchOperationToken(seeded.runId))

        assertThat(internalBrandStateClient.getBrandState(seeded.brandToken))
            .isEqualTo(Brand.State.ASSISTED_UPLOAD_PENDING)
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests.single().emailData!!.productsWithErrorsCount)
            .isEqualTo(1L)
    }

    @Test
    fun `markImportRunAsSuccess skips brand state changes and admin comments for a bulk uploader dry run`() {
        assertMarkImportRunAsSuccessSkipsSideEffects(mode = DRY_RUN)
    }

    @Test
    fun `markImportRunAsSuccess treats an unknown mode as a dry run and skips side effects`() {
        assertMarkImportRunAsSuccessSkipsSideEffects(mode = MODE_UNKNOWN)
    }

    private fun assertMarkImportRunAsSuccessSkipsSideEffects(mode: Mode) {
        val seeded = seedImportRunSubmittedBy(
            submitterIsEmployee = true,
            mode = mode,
            brandState = Brand.State.SELF_SERVE_PRODUCT_UPLOAD,
        )

        every { brandBulkProductService.getBulkProductImportRunDetails(any(), any()) } returns
            BulkProductImportRunDetails(
                runOverview = BulkProductImportRunOverview(fileIsInvalid = true, productsWithErrorsCount = 1L),
            )

        transitioner.markImportRunAsSuccess(seeded.runId, currentBatchOperationToken(seeded.runId))

        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
        assertThat(internalBrandStateClient.getBrandState(seeded.brandToken))
            .isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)
        assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken)).isEmpty()
    }

    @Test
    fun `markImportRunAsSuccess returns bulk uploader dry run to pending without sending email`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)
        seedRowErrorLog(importRunId)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            assertThat(dbRun.status).isEqualTo(PENDING)
        }
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
        assertThat(countLogs(importRunId)).isEqualTo(1)
        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue ROW_ERRORS,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `markImportRunAsSuccess records clean dry run and time to clean`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)
        clock.advance(5_000)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .hasMinValueOf(5_000)
            .hasMaxValueOf(5_000)
    }

    @Test
    fun `markImportRunAsSuccess labels unknown mode as dry run and records time to clean`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = MODE_UNKNOWN)
        clock.advance(5_000)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .hasMinValueOf(5_000)
            .hasMaxValueOf(5_000)
    }

    @Test
    fun `time to clean measures the current pass instead of run creation`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)
        clock.advance(60_000)
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            val dbBatchOperation = dbBatchOperationFactory.create(session, dbRun.userToken!!)
            dbRun.batchOperationToken = dbBatchOperation.token
            session.update(dbRun)
        }
        clock.advance(2_000)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .hasMinValueOf(2_000)
            .hasMaxValueOf(2_000)
    }

    @Test
    fun `recording a pass still counts the outcome when the batch operation is missing`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)
        val missingBatchOperationToken = Token.generate<BATCH_OPERATION>()
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            dbRun.batchOperationToken = missingBatchOperationToken
            session.update(dbRun)
        }

        metricsRecorder().recordSuccessfulPass(importRunId, missingBatchOperationToken)

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `recording a pass is skipped once the run has moved on to a new batch`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)
        val completedBatchOperationToken = currentBatchOperationToken(importRunId)
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            dbRun.batchOperationToken = dbBatchOperationFactory.create(session, dbRun.userToken!!).token
        }

        metricsRecorder().recordSuccessfulPass(importRunId, completedBatchOperationToken)

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .recordedNoMetrics()
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `markImportRunAsSuccess completes bulk uploader commit run and sends email`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = COMMIT)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            assertThat(dbRun.status).isEqualTo(COMPLETE)
        }
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests.single().emailData!!.bulkProductImportRunToken)
            .isEqualTo(runToken(importRunId).id)
        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue COMMIT,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `markImportRunAsSuccess completes validation only run`() {
        val importRunId = seedImportRun(type = VALIDATION_ONLY, mode = null)

        transitioner.markImportRunAsSuccess(importRunId, currentBatchOperationToken(importRunId))

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            assertThat(dbRun.status).isEqualTo(COMPLETE)
        }
    }

    @Test
    fun `markImportRunAsSuccess ignores a completion from a previous batch`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = COMMIT)
        val previousBatchOperationToken = currentBatchOperationToken(importRunId)
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            dbRun.batchOperationToken = dbBatchOperationFactory.create(session, dbRun.userToken!!).token
            dbRun.status = SUBMITTED
        }

        val newStatus = transitioner.markImportRunAsSuccess(importRunId, previousBatchOperationToken)

        assertThat(newStatus).isNull()
        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogsBulkProductImportRunQueries.findById(session, importRunId).status).isEqualTo(SUBMITTED)
        }
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
    }

    @Test
    fun `markImportRunAsSuccess does nothing for a run that is already complete`() {
        val seeded = seedImportRunSubmittedBy(submitterIsEmployee = true, mode = COMMIT)
        val batchToken = currentBatchOperationToken(seeded.runId)

        assertThat(transitioner.markImportRunAsSuccess(seeded.runId, batchToken)).isEqualTo(COMPLETE)
        val completedVersion = importRunVersion(seeded.runId)

        assertThat(transitioner.markImportRunAsSuccess(seeded.runId, batchToken)).isNull()
        assertThat(importRunVersion(seeded.runId)).isEqualTo(completedVersion)
        assertBulkUploadCompleteEmailSentFor(seeded)
        assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken)).hasSize(1)
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).containsExactly(
            CreateBulkProductImportRunOverviewJob(importRunId = seeded.runId, batchOperationToken = batchToken),
        )
    }

    @Test
    fun `markImportRunAsFailure does nothing for a run that is already complete`() {
        val runId = seedImportRun(type = BULK_UPLOADER, mode = COMMIT, status = COMPLETE)
        val batchToken = currentBatchOperationToken(runId)
        val completedVersion = importRunVersion(runId)

        assertThat(transitioner.markImportRunAsFailure(batchToken, ERROR_MESSAGE)).isFalse()
        transactor.callPrimaryReadOnly { session ->
            assertThat(BatchOperationQueries.findByToken(session, batchToken).items).isEmpty()
        }
        assertThat(importRunVersion(runId)).isEqualTo(completedVersion)
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
        assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).isEmpty()
    }

    @Test
    fun `success and failure skip a COMPLETE run without locking it`() {
        val runId = seedImportRun(type = BULK_UPLOADER, mode = COMMIT, status = COMPLETE)
        val batchToken = currentBatchOperationToken(runId)
        val primary = transactor
        val lockRejectingTransactor = object : Transactor by primary {
            override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T {
                return primary.callPrimary(retryStrategy) { session ->
                    val lockRejectingSession = object : WriteSession by session {
                        override fun <T : DbEntity> lockForUpdate(entity: T): T {
                            error("An already-complete run must not take a row lock")
                        }
                    }
                    block(lockRejectingSession)
                }
            }
        }
        val transitionerWithoutLocks = buildTransitioner(lockRejectingTransactor)

        assertThat(transitionerWithoutLocks.markImportRunAsSuccess(runId, batchToken)).isNull()
        assertThat(transitionerWithoutLocks.markImportRunAsFailure(batchToken, ERROR_MESSAGE)).isFalse()
    }

    /**
     * Checks the outcome for whichever interleaving occurs without forcing the transactions to overlap.
     * The already-complete tests check the no-op behavior; this test does not require lock contention.
     */
    @Test
    fun `two completion attempts return COMPLETE once and emit effects once`() {
        val seeded = seedImportRunSubmittedBy(submitterIsEmployee = true, mode = COMMIT, status = IN_PROGRESS)
        val batchToken = currentBatchOperationToken(seeded.runId)
        val initializedTransitioner = transitioner
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val completions = List(2) {
                executor.submit<ImportStatus?> {
                    check(start.await(10, SECONDS))
                    initializedTransitioner.markImportRunAsSuccess(seeded.runId, batchToken)
                }
            }
            start.countDown()

            assertThat(completions.map { it.get(30, SECONDS) }).containsExactlyInAnyOrder(COMPLETE, null)
            assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).hasSize(1)
            assertThat(jobPublisher.delayedJobs<CreateBulkProductImportRunOverviewJob>()).hasSize(1)
            assertThat(actionDescriptionsForBulkProductUploadComments(seeded.brandToken)).hasSize(1)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `markImportRunAsFailure returns bulk uploader dry run to pending without sending email`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)

        assertThat(transitioner.markImportRunAsFailure(currentBatchOperationToken(importRunId), "file invalid")).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findById(session, importRunId)
            assertThat(dbRun.status).isEqualTo(PENDING)
        }
        assertThat(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests).isEmpty()
        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue FILE_INVALID,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `recording a pass labels an unlinked run as NONE requisition type`() {
        val importRunId = seedImportRun(type = BULK_UPLOADER, mode = DRY_RUN)

        metricsRecorder().recordSuccessfulPass(importRunId, currentBatchOperationToken(importRunId))

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue NONE,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue NONE,
            )
            .hasMinValueOf(0)
    }

    @Test
    fun `recording a pass labels UPDATE_EXISTING_PRODUCTS requisition runs`() {
        val importRunId = seedImportRun(
            type = BULK_UPLOADER,
            mode = DRY_RUN,
            requisitionType = BrandCatalogUpdateRequisition.Type.UPDATE_EXISTING_PRODUCTS,
        )

        metricsRecorder().recordSuccessfulPass(importRunId, currentBatchOperationToken(importRunId))

        MetricAssert.assertThatMetric(BulkProductImportPassMetric)
            .withLabels(
                OUTCOME withValue CLEAN,
                MODE withValue DRY_RUN,
                CALLER withValue AGENT,
                REQUISITION_TYPE withValue UPDATE_EXISTING_PRODUCTS,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(BulkProductImportPassTimeToCleanMetric)
            .withLabels(
                BulkProductImportPassTimeToCleanMetric.Labels.CALLER withValue AGENT,
                BulkProductImportPassTimeToCleanMetric.Labels.REQUISITION_TYPE withValue UPDATE_EXISTING_PRODUCTS,
            )
            .hasMinValueOf(0)
    }

    private fun seedImportRun(
        type: ImportType,
        mode: Mode?,
        requisitionType: BrandCatalogUpdateRequisition.Type? = null,
        status: ImportStatus = IN_PROGRESS,
    ): Id<DbCatalogsBulkProductImportRun> {
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        internalUserIdentityServiceApi.setEmployeeStatus(userToken, isEmployee = true)
        internalBrandStateServiceApi.setBrandState(brandToken, Brand.State.NEW)
        val requisitionToken = requisitionType?.let { typeValue ->
            val token = Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>()
            internalBrandCatalogUpdateRequisitionServiceApi.addRequisition(
                requisitionToken = token,
                brandToken = brandToken,
                type = typeValue,
            )
            token
        }
        return transactor.callPrimary { session ->
            val dbBatchOperation = dbBatchOperationFactory.create(session, userToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate<BULK_PRODUCT_IMPORT_RUN>(),
                documentId = FIRST_DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = type,
                batchOperationToken = dbBatchOperation.token,
                brandCatalogUpdateRequisitionToken = requisitionToken,
                mode = mode,
            )
            dbRun.productsToProcessCount = 1L
            dbRun.status = status
            dbRun.id
        }
    }

    private fun importRunVersion(runId: Id<DbCatalogsBulkProductImportRun>): Long {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, runId).version
        }
    }

    private fun currentBatchOperationToken(importRunId: Id<DbCatalogsBulkProductImportRun>): Token<BATCH_OPERATION> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, importRunId).batchOperationToken!!
        }
    }

    private fun seedRowErrorLog(importRunId: Id<DbCatalogsBulkProductImportRun>) {
        transactor.callPrimary { session ->
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = CatalogsBulkProductImportRunQueries.findById(session, importRunId).token,
                rowNumber = 4,
                error = BulkImportError(
                    localizedMessage = ERROR_MESSAGE,
                    englishMessage = ERROR_MESSAGE,
                ),
            )
        }
    }

    private fun countLogs(importRunId: Id<DbCatalogsBulkProductImportRun>): Int {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session = session,
                importRunId = importRunId,
                limit = 100,
                lastRowNum = null,
                lastId = null,
                fileLevelNotesAtRunLevel = false,
            ).size
        }
    }

    private fun assertBulkUploadCompleteEmailSentFor(seeded: SeededRun) {
        with(internalBulkImportExportEmailServiceApi.bulkUploadCompleteRequests.single().emailData!!) {
            assertThat(bulkProductImportRunToken).isEqualTo(runToken(seeded.runId).id)
            assertThat(brandToken).isEqualTo(seeded.brandToken.id)
            assertThat(userToken).isEqualTo(seeded.submitterToken.id)
        }
    }

    private data class SeededRun(
        val brandToken: Token<BRAND>,
        val submitterToken: Token<USER>,
        val runId: Id<DbCatalogsBulkProductImportRun>,
    )
}
