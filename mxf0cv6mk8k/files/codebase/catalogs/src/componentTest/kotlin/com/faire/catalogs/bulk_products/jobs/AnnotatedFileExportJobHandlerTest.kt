package com.faire.catalogs.bulk_products.jobs

import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk.Factory
import com.faire.catalogs.bulk_products.file_stores.FakeBrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SELECTED_ROW_NUMBER = 7
private val ANNOTATED_FILE = "annotated workbook".toByteArray()

private val annotatedWorkbookExporter: AnnotatedWorkbookExporter = mockk()

private object AnnotatedFileExportJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
        install(FakeInternalBulkImportExportEmailClientModule)

        bind<InternalBulkImportExportEmailClient>()
        bind<BrandExportedCatalogFileStore>().to<FakeBrandExportedCatalogFileStore>()
        bind<AnnotatedWorkbookExporter>().toInstance(annotatedWorkbookExporter)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class AnnotatedFileExportJobHandlerTest {
    @MiskTestModule
    private val module = AnnotatedFileExportJobHandlerTestModule

    @Inject
    private lateinit var handler: AnnotatedFileExportJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var brandExportedCatalogFileStore: FakeBrandExportedCatalogFileStore

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    @BeforeEach
    fun stubAnnotatedWorkbookExporter() {
        every {
            annotatedWorkbookExporter.exportWithoutSizeGuard(
                brandToken = any(),
                runToken = any(),
                request = BulkProductImportRunAnnotatedFileRequest(
                    rowNumbers = listOf(SELECTED_ROW_NUMBER),
                    failedRowsOnly = true,
                ),
            )
        } returns ANNOTATED_FILE
    }

    @Test
    fun `handle uploads the annotated file, completes the export and emails the requester`() {
        val job = seedJob()

        val jobRun = handler.handle(job)

        assertThat(jobRun).isEqualTo(JobRun.done())
        val state = itemState(job.bulkProductExportChunkId)
        assertThat(state.completedAt).isNotNull()
        assertThat(state.errorMessage).isNull()
        val uploaded = s3Client.getInputStream(brandExportedCatalogFileStore.getBucketName(), state.documentId)
        assertThat(uploaded!!.readBytes()).isEqualTo(ANNOTATED_FILE)
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests.single().brandToken)
            .isEqualTo(job.brandToken.id)
    }

    @Test
    fun `handle skips an export that already completed`() {
        val job = seedJob()
        handler.handle(job)

        val jobRun = handler.handle(job)

        assertThat(jobRun).isEqualTo(
            JobRun.skip("DbCatalogsBulkProductExportChunk[${job.bulkProductExportChunkId}] already completed"),
        )
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests).hasSize(1)
    }

    @Test
    fun `onDeadLettered fails the export and emails the requester`() {
        val job = seedJob()
        val defaultTags = JobHandler.DeadLetterMetricTags(
            productArea = ProductArea.BULK_PRODUCT_EXPORT,
            jobPriority = JobPriority.LOW,
        )

        handler.onDeadLettered(job, JobRun.done(), defaultTags)

        assertThat(itemState(job.bulkProductExportChunkId).errorMessage).isEqualTo("Job retry limit exceeded")
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests.single().brandToken)
            .isEqualTo(job.brandToken.id)
    }

    private fun seedJob(): AnnotatedFileExportJob {
        val brandToken: Token<BRAND> = Token.generate()
        val userToken: Token<USER> = Token.generate()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val itemToken = BulkProductExportChunkKindResolver.annotatedFileItemToken(runToken)
        val chunkId = transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken, itemTokens = setOf(itemToken))
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "",
                endingKey = "",
                chunkNumber = 0,
                documentId = "2026/10/05/${dbBatchOperation.token}/0",
            ).id
        }
        return AnnotatedFileExportJob(
            bulkProductExportChunkId = chunkId,
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            rowNumbers = listOf(SELECTED_ROW_NUMBER),
            issueCodes = listOf(),
            failedRowsOnly = true,
        )
    }

    private fun itemState(chunkId: Id<DbCatalogsBulkProductExportChunk>): ItemState {
        return transactor.callPrimaryReadOnly { session ->
            val chunk = CatalogsBulkProductExportChunkQueries.findById(session, chunkId)
            val item = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session = session,
                batchOperationToken = chunk.batchOperationToken,
                itemToken = chunk.batchOperationItemToken,
            )
            ItemState(completedAt = item.completedAt, errorMessage = item.errorMessage, documentId = chunk.documentId)
        }
    }
}
