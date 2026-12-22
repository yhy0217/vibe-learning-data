package com.faire.catalogs.bulk_products

import com.faire.api.isTooManyRequests
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExportScheduler
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.jobs.AnnotatedFileExportJob
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.annotatedFileItemToken
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SELECTED_ROW_NUMBER = 42

private object AnnotatedFileExportSchedulerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class AnnotatedFileExportSchedulerTest {
    @MiskTestModule
    private val module = AnnotatedFileExportSchedulerTestModule

    @Inject
    private lateinit var scheduler: AnnotatedFileExportScheduler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private val userToken = Token.generate<USER>()
    private val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
    private val request = BulkProductImportRunAnnotatedFileRequest(
        rowNumbers = listOf(SELECTED_ROW_NUMBER),
        issueCodes = listOf(BulkProductImportIssue.Code.CELL_TOO_LONG),
        failedRowsOnly = true,
    )

    @Test
    fun `schedules one annotated file chunk for the run and publishes its job`() {
        val brandToken = brandBuilderProvider.get().build().token

        val batchOperationToken = scheduler.schedule(brandToken, userToken, runToken, request)

        val chunk = findChunk(batchOperationToken)
        assertThat(chunk).isEqualTo(
            ScheduledChunk(
                id = chunk.id,
                batchOperationItemToken = annotatedFileItemToken(runToken),
                brandToken = brandToken,
                userToken = userToken,
                chunkNumber = 0,
            ),
        )
        assertThat(jobPublisher.publishedJobs<AnnotatedFileExportJob>()).containsExactly(
            AnnotatedFileExportJob(
                bulkProductExportChunkId = chunk.id,
                brandToken = brandToken,
                bulkProductImportRunToken = runToken,
                rowNumbers = listOf(SELECTED_ROW_NUMBER),
                issueCodes = listOf(BulkProductImportIssue.Code.CELL_TOO_LONG),
                failedRowsOnly = true,
            ),
        )
    }

    @Test
    fun `refuses a second annotated file export while one is in progress for the same user`() {
        val brandToken = brandBuilderProvider.get().build().token
        scheduler.schedule(brandToken, userToken, runToken, request)

        assertThatThrownBy { scheduler.schedule(brandToken, userToken, Token.generate(), request) }
            .isTooManyRequests("Another annotated file export is in progress")
    }

    @Test
    fun `allows a new annotated file export once the rate limit window has elapsed`() {
        val brandToken = brandBuilderProvider.get().build().token
        scheduler.schedule(brandToken, userToken, runToken, request)
        clock.advance(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES) + 1L, TimeUnit.MINUTES)

        scheduler.schedule(brandToken, userToken, runToken, request)

        assertThat(jobPublisher.publishedJobs<AnnotatedFileExportJob>()).hasSize(2)
    }

    @Test
    fun `is not blocked by a catalog export in progress for the same user`() {
        val brandToken = brandBuilderProvider.get().build().token
        seedInProgressCatalogExport(brandToken)

        scheduler.schedule(brandToken, userToken, runToken, request)

        assertThat(jobPublisher.publishedJobs<AnnotatedFileExportJob>()).hasSize(1)
    }

    private data class ScheduledChunk(
        val id: Id<DbCatalogsBulkProductExportChunk>,
        val batchOperationItemToken: String,
        val brandToken: Token<BRAND>,
        val userToken: Token<USER>?,
        val chunkNumber: Int,
    )

    private fun findChunk(batchOperationToken: Token<BATCH_OPERATION>): ScheduledChunk {
        return transactor.callPrimaryReadOnly { session ->
            val dbChunk = CatalogsBulkProductExportChunkQueries.singleByBatchOperationToken(session, batchOperationToken)
            ScheduledChunk(
                id = dbChunk.id,
                batchOperationItemToken = dbChunk.batchOperationItemToken,
                brandToken = dbChunk.brandToken,
                userToken = dbChunk.userToken,
                chunkNumber = dbChunk.chunkNumber,
            )
        }
    }

    private fun seedInProgressCatalogExport(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            val itemToken = "${dbBatchOperation.token}::0"
            batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "A",
                endingKey = "Z",
                chunkNumber = 0,
                documentId = "doc-0",
            )
        }
    }
}
