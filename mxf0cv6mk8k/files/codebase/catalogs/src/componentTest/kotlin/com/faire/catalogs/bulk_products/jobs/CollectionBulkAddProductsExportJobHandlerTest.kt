package com.faire.catalogs.bulk_products.jobs

import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.file_stores.FakeBrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.PartitionBookmark
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val COLLECTION_BULK_ADD_PRODUCTS = "SKU,Product name\n".toByteArray()

private val collectionBulkAddProductsWriter: CollectionBulkAddProductsWriter = mockk()

private object CollectionBulkAddProductsExportJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
        install(FakeInternalBulkImportExportEmailClientModule)

        bind<InternalBulkImportExportEmailClient>()
        bind<BrandExportedCatalogFileStore>().to<FakeBrandExportedCatalogFileStore>()
        bind<CollectionBulkAddProductsWriter>().toInstance(collectionBulkAddProductsWriter)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class CollectionBulkAddProductsExportJobHandlerTest {
    @MiskTestModule
    private val module = CollectionBulkAddProductsExportJobHandlerTestModule

    @Inject
    private lateinit var handler: CollectionBulkAddProductsExportJobHandler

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
    fun stubCollectionBulkAddProductsWriter() {
        every {
            collectionBulkAddProductsWriter.writePartition(exportFilters = any(), partition = any(), pageSize = any())
        } returns COLLECTION_BULK_ADD_PRODUCTS
    }

    @Test
    fun `handle uploads the file, completes the export and emails the requester`() {
        val job = seedJobs(chunkCount = 1).single()

        val jobRun = handler.handle(job)

        assertThat(jobRun).isEqualTo(JobRun.done())
        val state = itemState(job.bulkProductExportChunkId)
        assertThat(state.completedAt).isNotNull()
        assertThat(state.errorMessage).isNull()
        val uploaded = s3Client.getInputStream(brandExportedCatalogFileStore.getBucketName(), state.documentId)
        assertThat(uploaded!!.readBytes()).isEqualTo(COLLECTION_BULK_ADD_PRODUCTS)
        val emailRequests = internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests
        assertThat(emailRequests.single().brandToken).isEqualTo(job.exportFilters.brandToken.id)
    }

    @Test
    fun `handle skips an export that already completed`() {
        val job = seedJobs(chunkCount = 1).single()
        handler.handle(job)

        val jobRun = handler.handle(job)

        assertThat(jobRun).isEqualTo(
            JobRun.skip("DbCatalogsBulkProductExportChunk[${job.bulkProductExportChunkId}] already completed"),
        )
        assertThat(internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests)
            .hasSize(1)
    }

    private fun seedJobs(chunkCount: Int): List<CollectionBulkAddProductsExportJob> {
        val brandToken: Token<BRAND> = Token.generate()
        val userToken: Token<USER> = Token.generate()
        val requestedAt = DateTime(2026, 12, 2, 12, 0, DateTimeZone.UTC)
        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            (0 until chunkCount).map { chunkNumber ->
                val itemToken = BulkProductExportChunkKindResolver.collectionBulkAddProductsItemToken(
                    requestedAt,
                    chunkNumber,
                )
                batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
                val chunkId = dbBulkProductExportChunkFactory.create(
                    session = session,
                    batchOperationToken = dbBatchOperation.token,
                    batchOperationItemToken = itemToken,
                    brandToken = brandToken,
                    userToken = userToken,
                    startingKey = "A$chunkNumber",
                    endingKey = "Z$chunkNumber",
                    chunkNumber = chunkNumber,
                    documentId = "2026/12/02/${dbBatchOperation.token}/$chunkNumber",
                ).id
                CollectionBulkAddProductsExportJob(
                    bulkProductExportChunkId = chunkId,
                    partition = Partition(
                        start = PartitionBookmark("A$chunkNumber", Id.generate()),
                        end = PartitionBookmark("Z$chunkNumber", Id.generate()),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    exportFilters = ExportProductFilters(brandToken = brandToken, currentTimeInMillis = 0L),
                )
            }
        }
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
