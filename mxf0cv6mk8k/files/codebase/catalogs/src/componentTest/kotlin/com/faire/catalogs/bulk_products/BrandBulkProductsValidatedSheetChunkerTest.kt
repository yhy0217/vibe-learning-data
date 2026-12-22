package com.faire.catalogs.bulk_products

import com.faire.api.isIllegalStateException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductsChunkContext
import com.faire.catalogs.bulk_products.service.BrandBulkProductsValidatedSheetChunker
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ChunkerKeyValidator
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val DOCUMENT_ID = "doc-chunker"
private val COLUMNS = listOf(PRODUCT_NAME, PRODUCT_TYPE, STATUS_V2)

private object BrandBulkProductsValidatedSheetChunkerTestModule : KAbstractModule() {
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
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsValidatedSheetChunkerTest {
    @MiskTestModule
    private val module = BrandBulkProductsValidatedSheetChunkerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var bulkProductsSheetProductChunker: BulkProductsSheetProductChunker

    @Inject
    private lateinit var chunkerKeyValidator: ChunkerKeyValidator

    @Inject
    private lateinit var productSheetStore: ProductSheetStore

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val succeededRuns = mutableListOf<Id<DbCatalogsBulkProductImportRun>>()

    private val bulkProductImportStateTransitioner = mockk<BulkProductImportStateTransitioner> {
        every { markImportRunAsSuccess(any(), any()) } answers {
            succeededRuns += firstArg<Id<DbCatalogsBulkProductImportRun>>()
            null
        }
    }

    private val chunker by lazy {
        BrandBulkProductsValidatedSheetChunker(
            transactor = transactor,
            bulkProductsSheetProductChunker = bulkProductsSheetProductChunker,
            chunkerKeyValidator = chunkerKeyValidator,
            jobPublisher = jobPublisher,
            bulkProductImportStateTransitioner = bulkProductImportStateTransitioner,
            dbBatchOperationFactory = dbBatchOperationFactory,
            productSheetStore = productSheetStore,
            settings = settings,
            llmBulkUploadAndActionsExperiment = mockk { every { isEnabled(any()) } returns false },
            brandBulkProductImageFileStore = mockk(),
            passPhotoAssignmentPlanner = mockk(),
            keyColumnProvider = BulkImportSheetTestSupport.keyColumnProvider(),
            bulkProductUploadPeteRecorder = mockk(),
        )
    }

    @Test
    fun `publishes an express queue job and uploads the chunk csv for a run within the express threshold`() {
        val context = seedRun()

        val result = chunkAndPublish(context, listOf("Baby Yoda Blanket"))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobsCount<ProductGroupImportJob>()).isEqualTo(0)
        val job = jobPublisher.publishedJobs<ExpressQueueProductGroupImportJob>().single()
        assertThat(job.productCsvByteRange).isNotNull()
        assertThat(job.documentId).isEqualTo(DOCUMENT_ID)
        val chunkDocumentId = productSheetStore.getDocumentId(baseImportDocumentId = DOCUMENT_ID)
        assertThat(s3Client.exists(productSheetStore.getBucketName(), chunkDocumentId)).isTrue()
    }

    @Test
    fun `publishes regular queue jobs for a run above the express threshold`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD, 0)
        val context = seedRun()

        chunkAndPublish(context, listOf("Baby Yoda Blanket"))

        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(0)
        assertThat(jobPublisher.publishedJobsCount<ProductGroupImportJob>()).isEqualTo(1)
    }

    @Test
    fun `records the number of products the run has to process`() {
        val context = seedRun()
        assertThat(productsToProcessCount(context)).isNull()

        chunkAndPublish(context, listOf("Thor Cape", "Batman Cape"))

        assertThat(productsToProcessCount(context)).isEqualTo(2)
        assertThat(batchOperationItemCount(context)).isEqualTo(2)
    }

    @Test
    fun `does not publish product jobs again for chunks that already have batch operation items`() {
        val context = seedRun()
        chunkAndPublish(context, listOf("Thor Cape"))
        jobPublisher.clearJobs<ExpressQueueProductGroupImportJob>()

        val result = chunkAndPublish(context, listOf("Thor Cape"))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(0)
        assertThat(batchOperationItemCount(context)).isEqualTo(1)
    }

    @Test
    fun `publishes product jobs on retry when the first attempt failed to publish`() {
        val context = seedRun()
        var publishFails = true
        lateinit var failPublish: () -> Unit
        failPublish = {
            if (publishFails) {
                jobPublisher.beforeNextPublish(failPublish)
                throw IllegalStateException("Thread was interrupted")
            }
        }
        jobPublisher.beforeNextPublish(failPublish)
        assertThatThrownBy { chunkAndPublish(context, listOf("Thor Cape")) }
            .isIllegalStateException("Thread was interrupted")
        assertThat(batchOperationItemCount(context)).isEqualTo(0)
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(0)

        publishFails = false
        val result = chunkAndPublish(context, listOf("Thor Cape"))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(batchOperationItemCount(context)).isEqualTo(1)
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(1)
    }

    @Test
    fun `keeps batch operation items of jobs already published when a later publish fails and publishes the rest on retry`() {
        val context = seedRun()
        val productNames = (1..15).map { "Product $it" }
        var publishFails = true
        lateinit var failEveryPublish: () -> Unit
        failEveryPublish = {
            if (publishFails) {
                jobPublisher.beforeNextPublish(failEveryPublish)
                throw IllegalStateException("Publish failed")
            }
        }
        jobPublisher.beforeNextPublish { jobPublisher.beforeNextPublish(failEveryPublish) }

        assertThatThrownBy { chunkAndPublish(context, productNames) }
            .isIllegalStateException("Publish failed")

        assertThat(batchOperationItemCount(context)).isEqualTo(10)
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(10)

        publishFails = false
        chunkAndPublish(context, productNames)

        assertThat(batchOperationItemCount(context)).isEqualTo(15)
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(15)
    }

    @Test
    fun `marks the run as successful without publishing jobs when the sheet has no products`() {
        val context = seedRun()

        val result = chunkAndPublish(context, productNames = listOf())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(0)
        assertThat(succeededRuns).containsExactly(context.importRunId)
    }

    @Test
    fun `rejects split rows of a deleted product with the deleted product error`() {
        val context = seedRun()
        val deletedProductToken = seedProduct(context.brandToken, SOFT_DELETED)
        val publishedProductToken = seedProduct(context.brandToken, PUBLISHED)
        val otherBrandDeletedProductToken = seedProduct(brandBuilderProvider.get().build().token, SOFT_DELETED)
        val importLogger = RecordingImportLogger()

        chunkAndPublishRows(
            context = context,
            columns = listOf(PRODUCT_NAME, PRODUCT_TOKEN, PRODUCT_TYPE, STATUS_V2),
            rowValues = listOf(
                listOf("Florida, Alligator Scene", deletedProductToken, "Puzzle", "Draft"),
                listOf("Gator Mug", publishedProductToken, "Mug", "Draft"),
                listOf("Other Brand Puzzle", otherBrandDeletedProductToken, "Puzzle", "Draft"),
                listOf("Florida, Blue Herons in grass", deletedProductToken, "Puzzle", "Draft"),
                listOf("Gator Mug", publishedProductToken, "Mug", "Draft"),
                listOf("Other Brand Puzzle", otherBrandDeletedProductToken, "Puzzle", "Draft"),
            ),
            importLogger = importLogger,
        )

        assertThat(importLogger.rowChunkErrors.map { (rowChunk, error) -> rowChunk.productToken to error.key })
            .containsExactly(
                deletedProductToken to "xlsx_bulk_uploader.error.deleted_product_edit",
                publishedProductToken to "xlsx_bulk_uploader.error.non_contiguous_rows",
                otherBrandDeletedProductToken to "xlsx_bulk_uploader.error.non_contiguous_rows",
                deletedProductToken to "xlsx_bulk_uploader.error.deleted_product_edit",
                publishedProductToken to "xlsx_bulk_uploader.error.non_contiguous_rows",
                otherBrandDeletedProductToken to "xlsx_bulk_uploader.error.non_contiguous_rows",
            )
        assertThat(importLogger.rowChunkErrors.first().second.englishMessage).contains("Florida, Alligator Scene")
    }

    private fun chunkAndPublish(context: BrandBulkProductsChunkContext, productNames: List<String>): JobRun {
        return chunkAndPublishRows(
            context = context,
            columns = COLUMNS,
            rowValues = productNames.map { productName -> listOf(productName, "Blanket", "Draft") },
            importLogger = RecordingImportLogger(),
        )
    }

    private fun chunkAndPublishRows(
        context: BrandBulkProductsChunkContext,
        columns: List<ProductColumnIdentifier>,
        rowValues: List<List<String>>,
        importLogger: ImportLogger,
    ): JobRun {
        val identifierRow = UnvalidatedRow(
            rowNumber = IDENTIFIER_ROW_INDEX + 1,
            cells = columns.mapIndexed { index, column -> cell(index, column.value) },
        )
        val headerRows = (1 until identifierRow.rowNumber).map { UnvalidatedRow(rowNumber = it, cells = listOf()) }
        val productRows = rowValues.mapIndexed { index, values ->
            UnvalidatedRow(
                rowNumber = identifierRow.rowNumber + index + 1,
                cells = values.mapIndexed { cellIndex, value -> cell(cellIndex, value) },
            )
        }
        val sheet = UnvalidatedSheet(name = "Products", rows = headerRows + identifierRow + productRows)

        return chunker.chunkAndPublish(
            context = context,
            unvalidatedProductSheet = sheet,
            identifierRow = identifierRow,
            importLogger = importLogger,
        )
    }

    private fun cell(columnIndex: Int, value: String): UnvalidatedCell {
        return UnvalidatedCell(columnIndex = columnIndex, type = CellType.String, value = value)
    }

    private fun productsToProcessCount(context: BrandBulkProductsChunkContext): Long? {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findById(session, context.importRunId).productsToProcessCount
        }
    }

    private fun batchOperationItemCount(context: BrandBulkProductsChunkContext): Int {
        return transactor.callPrimaryReadOnly { session ->
            BatchOperationQueries.findByToken(session, context.batchOperationToken).items.size
        }
    }

    private fun seedRun(): BrandBulkProductsChunkContext {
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
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperation.token,
                mode = COMMIT,
            )
            BrandBulkProductsChunkContext(
                importRunId = dbRun.id,
                documentId = DOCUMENT_ID,
                importType = BULK_UPLOADER,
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

    private fun seedProduct(brandToken: Token<BRAND>, lifecycleState: LifecycleState): String {
        return checkNotNull(
            productBuilderProvider.get()
                .setLifecycleState(lifecycleState)
                .build(brandToken)
                .token,
        )
    }
}
