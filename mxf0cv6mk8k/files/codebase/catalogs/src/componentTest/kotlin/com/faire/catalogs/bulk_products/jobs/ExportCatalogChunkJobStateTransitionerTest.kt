package com.faire.catalogs.bulk_products.jobs

import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk.Factory
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore.Companion.CATALOG_EXPIRATION_DAYS
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.getTimestamp
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val FAILED_JOB_MESSAGE = "Job retry limit exceeded"
private const val ABORTED_PRE_EMPTIVELY_MESSAGE = "Failed pre-emptively due to other failure"

private object ExportCatalogChunkJobStateTransitionerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
        install(FakeInternalBulkImportExportEmailClientModule)

        bind<InternalBulkImportExportEmailClient>()
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class ExportCatalogChunkJobStateTransitionerTest {
    @MiskTestModule
    private val module = ExportCatalogChunkJobStateTransitionerTestModule

    @Inject
    private lateinit var transitioner: ExportCatalogChunkJobStateTransitioner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    private fun seedBatchOperationWithChunks(
        chunkCount: Int,
        itemTokenOf: ((chunkNumber: Int) -> String)? = null,
    ): Pair<Token<BATCH_OPERATION>, List<Id<DbCatalogsBulkProductExportChunk>>> {
        val brandToken = Token.generate<BRAND>()
        val userToken: Token<USER> = Token.generate()

        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)

            val chunkIds = (0 until chunkCount).map { chunkNumber ->
                val itemToken = itemTokenOf?.invoke(chunkNumber) ?: "${dbBatchOperation.token}::$chunkNumber"
                batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
                dbBulkProductExportChunkFactory.create(
                    session = session,
                    batchOperationToken = dbBatchOperation.token,
                    batchOperationItemToken = itemToken,
                    brandToken = brandToken,
                    userToken = userToken,
                    startingKey = "A$chunkNumber",
                    endingKey = "Z$chunkNumber",
                    chunkNumber = chunkNumber,
                    documentId = "doc-$chunkNumber",
                ).id
            }

            dbBatchOperation.token to chunkIds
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
            ItemState(completedAt = item.completedAt, errorMessage = item.errorMessage)
        }
    }

    private fun failItemDirectly(chunkId: Id<DbCatalogsBulkProductExportChunk>, errorMessage: String) {
        transactor.callPrimary { session ->
            val chunk = CatalogsBulkProductExportChunkQueries.findById(session, chunkId)
            val item = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session = session,
                batchOperationToken = chunk.batchOperationToken,
                itemToken = chunk.batchOperationItemToken,
            )
            item.fail(clock, errorMessage)
            session.update(item)
        }
    }

    @Test
    fun `completeChunk sends the completion email once all chunks are complete`() {
        val (batchOperationToken, chunkIds) = seedBatchOperationWithChunks(2)

        transitioner.completeChunk(chunkIds[0])
        assertThat(itemState(chunkIds[0]).completedAt).isNotNull()
        assertThat(sentEmailCount()).isEqualTo(0)

        transitioner.completeChunk(chunkIds[1])
        assertThat(itemState(chunkIds[1]).completedAt).isNotNull()
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests.single().emailData!!.batchOperationToken)
            .isEqualTo(batchOperationToken.id)
    }

    @Test
    fun `completeChunk detects overall failure when a sibling chunk already failed`() {
        val (_, chunkIds) = seedBatchOperationWithChunks(2)
        failItemDirectly(chunkIds[0], "pre-existing failure")

        transitioner.completeChunk(chunkIds[1])

        assertThat(itemState(chunkIds[1]).completedAt).isNotNull()
        assertThat(sentEmailCount()).isEqualTo(1)
    }

    @Test
    fun `failChunkAndAbortExport marks the chunk failed and aborts pending siblings, sending a single email`() {
        val (_, chunkIds) = seedBatchOperationWithChunks(3)

        transitioner.failChunkAndAbortExport(chunkIds[0])

        assertThat(itemState(chunkIds[0]).errorMessage).isEqualTo(FAILED_JOB_MESSAGE)
        assertThat(itemState(chunkIds[1]).errorMessage).isEqualTo(ABORTED_PRE_EMPTIVELY_MESSAGE)
        assertThat(itemState(chunkIds[2]).errorMessage).isEqualTo(ABORTED_PRE_EMPTIVELY_MESSAGE)
        assertThat(sentEmailCount()).isEqualTo(1)
    }

    @Test
    fun `failChunkAndAbortExport skips the abort step, and does not send an email, when it is the only pending chunk`() {
        val (_, chunkIds) = seedBatchOperationWithChunks(1)

        transitioner.failChunkAndAbortExport(chunkIds[0])

        assertThat(itemState(chunkIds[0]).errorMessage).isEqualTo(FAILED_JOB_MESSAGE)
        assertThat(sentEmailCount()).isEqualTo(0)
    }

    @Test
    fun `abortExport is a no-op once the export has already completed`() {
        val (batchOperationToken, chunkIds) = seedBatchOperationWithChunks(1)

        transitioner.completeChunk(chunkIds[0])
        assertThat(sentEmailCount()).isEqualTo(1)

        transitioner.abortExport(batchOperationToken)

        assertThat(sentEmailCount()).isEqualTo(1)
    }

    @Test
    fun `completeChunk sends the annotated file email when an annotated file export completes`() {
        val (batchOperationToken, chunkId) = seedSingleChunkExport(annotatedFileItemToken())

        transitioner.completeChunk(chunkId)

        assertThat(itemState(chunkId).completedAt).isNotNull()
        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests.single().batchOperationToken)
            .isEqualTo(batchOperationToken.id)
    }

    @Test
    fun `completeChunk sends the bulk add products email listing every chunk once a bulk add products export completes`() {
        val (batchOperationToken, chunkIds) = seedBatchOperationWithChunks(2) { chunkNumber ->
            "collection-bulk-add-products::2026-12-02::$chunkNumber"
        }

        transitioner.completeChunk(chunkIds[1])
        transitioner.completeChunk(chunkIds[0])

        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests).isEmpty()
        with(internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.single()) {
            assertThat(this.batchOperationToken).isEqualTo(batchOperationToken.id)
            assertThat(downloadFiles.map { it.fileName }).containsExactly(
                BulkProductExportChunkKindResolver.resolveFileName(
                    "collection-bulk-add-products::2026-12-02::0",
                    chunkNumber = 0,
                ),
                BulkProductExportChunkKindResolver.resolveFileName(
                    "collection-bulk-add-products::2026-12-02::1",
                    chunkNumber = 1,
                ),
            )
            assertThat(downloadFiles.map { it.downloadUrl }).doesNotContainNull()
            assertThat(downloadFiles.map { it.firstProductName to it.lastProductName })
                .containsExactly("A0" to "Z0", "A1" to "Z1")
            assertThat(expiresAt)
                .isEqualTo(clock.currentDateTime().plusDays(CATALOG_EXPIRATION_DAYS).getTimestamp())
        }
    }

    @Test
    fun `failChunkAndAbortExport sends a single bulk add products email when a bulk add products export fails`() {
        val (batchOperationToken, chunkIds) = seedBatchOperationWithChunks(2) { chunkNumber ->
            "collection-bulk-add-products::2026-12-02::$chunkNumber"
        }

        transitioner.failChunkAndAbortExport(chunkIds[0])

        assertThat(itemState(chunkIds[1]).errorMessage).isEqualTo(ABORTED_PRE_EMPTIVELY_MESSAGE)
        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests).isEmpty()
        with(internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.single()) {
            assertThat(this.batchOperationToken).isEqualTo(batchOperationToken.id)
            assertThat(downloadFiles.map { it.downloadUrl }).containsOnlyNulls()
        }
    }

    @Test
    fun `failChunk fails the last pending chunk and sends the completion email`() {
        val (batchOperationToken, chunkId) = seedSingleChunkExport(annotatedFileItemToken())

        transitioner.failChunk(chunkId)

        assertThat(itemState(chunkId).errorMessage).isEqualTo(FAILED_JOB_MESSAGE)
        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests).isEmpty()
        assertThat(internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests.single().batchOperationToken)
            .isEqualTo(batchOperationToken.id)
    }

    @Test
    fun `failChunk waits for pending siblings before sending the email`() {
        val (_, chunkIds) = seedBatchOperationWithChunks(2)

        transitioner.failChunk(chunkIds[0])

        assertThat(itemState(chunkIds[0]).errorMessage).isEqualTo(FAILED_JOB_MESSAGE)
        assertThat(itemState(chunkIds[1]).completedAt).isNull()
        assertThat(sentEmailCount()).isEqualTo(0)
    }

    private fun annotatedFileItemToken(): String {
        return BulkProductExportChunkKindResolver.annotatedFileItemToken(Token.generate<BULK_PRODUCT_IMPORT_RUN>())
    }

    private fun seedSingleChunkExport(
        itemToken: String,
    ): Pair<Token<BATCH_OPERATION>, Id<DbCatalogsBulkProductExportChunk>> {
        val brandToken = Token.generate<BRAND>()
        val userToken: Token<USER> = Token.generate()

        return transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken, itemTokens = setOf(itemToken))
            val chunkId = dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "",
                endingKey = "",
                chunkNumber = 0,
                documentId = "doc-0",
            ).id
            dbBatchOperation.token to chunkId
        }
    }

    private fun sentEmailCount(): Int {
        return internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests.size +
            internalBulkImportExportEmailServiceApi.annotatedFileExportCompleteRequests.size +
            internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.size
    }

    private data class ItemState(val completedAt: DateTime?, val errorMessage: String?)
}
