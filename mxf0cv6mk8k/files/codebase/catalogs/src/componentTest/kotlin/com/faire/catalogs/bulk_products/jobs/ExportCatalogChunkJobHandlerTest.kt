package com.faire.catalogs.bulk_products.jobs

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.FakeBrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.PartitionBookmark
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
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
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CHUNK_NUMBER = 0

private val bulkProductsExportGenerator: BulkProductsExportGenerator = mockk()

private object ExportCatalogChunkJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<BrandExportedCatalogFileStore>().to<FakeBrandExportedCatalogFileStore>()
                        bind<BulkProductsExportGenerator>().toInstance(bulkProductsExportGenerator)
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class ExportCatalogChunkJobHandlerTest {
    @MiskTestModule
    private val module = ExportCatalogChunkJobHandlerTestModule

    @Inject
    private lateinit var handler: ExportCatalogChunkJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var brandExportedCatalogFileStore: FakeBrandExportedCatalogFileStore

    @Inject
    private lateinit var s3Client: S3Client

    private fun seedChunk(): Id<DbCatalogsBulkProductExportChunk> {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken: Token<USER> = Token.generate()

        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            val itemToken = "${dbBatchOperation.token}::$CHUNK_NUMBER"
            batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "A",
                endingKey = "Z",
                chunkNumber = CHUNK_NUMBER,
                documentId = "2021/01/01/${dbBatchOperation.token}/$CHUNK_NUMBER",
            ).id
        }
    }

    private fun buildJob(bulkProductExportChunkId: Id<DbCatalogsBulkProductExportChunk>): ExportCatalogChunkJob {
        return ExportCatalogChunkJob(
            bulkProductExportChunkId = bulkProductExportChunkId,
            partition = Partition(
                start = PartitionBookmark("A", Id.generate()),
                end = PartitionBookmark("Z", Id.generate()),
            ),
            localeKey = LocaleKey.ENGLISH,
            exportFilters = ExportProductFilters(
                brandToken = Token.generate(),
                currentTimeInMillis = 0L,
            ),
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

    @BeforeEach
    fun stubExportGenerator() {
        every {
            bulkProductsExportGenerator.generate(
                exportFilters = any(),
                sortBy = any(),
                brandToken = any(),
                columnFilters = any(),
                partition = any(),
                exportTemplateType = any(),
            )
        } returns listOf(emptySheet())
    }

    @Test
    fun `handle generates the sheet, uploads it, and marks the chunk complete`() {
        val chunkId = seedChunk()

        val jobRun = handler.handle(buildJob(chunkId))

        assertThat(jobRun).isEqualTo(JobRun.done())
        val state = itemState(chunkId)
        assertThat(state.completedAt).isNotNull()

        val uploaded = s3Client.getInputStream(brandExportedCatalogFileStore.getBucketName(), state.documentId)
        assertThat(uploaded).isNotNull()
    }

    @Test
    fun `handle skips processing when the chunk is already complete`() {
        val chunkId = seedChunk()
        handler.handle(buildJob(chunkId))

        val jobRun = handler.handle(buildJob(chunkId))

        assertThat(jobRun).isEqualTo(JobRun.skip("DbCatalogsBulkProductExportChunk[$chunkId] already completed"))
    }

    @Test
    fun `onDeadLettered fails the chunk`() {
        val chunkId = seedChunk()
        val defaultTags = JobHandler.DeadLetterMetricTags(
            productArea = ProductArea.BULK_PRODUCT_EXPORT,
            jobPriority = JobPriority.LOW,
        )

        handler.onDeadLettered(buildJob(chunkId), JobRun.done(), defaultTags)

        assertThat(itemState(chunkId).errorMessage).isEqualTo("Job retry limit exceeded")
    }
}

private fun emptySheet(): WritableSheet = WritableSheet(
    name = "Products",
    rows = listOf(),
    configuration = SheetConfiguration(numHeaderRows = 0, columnDefinitions = listOf()),
)
