package com.faire.catalogs.bulk_products

import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brand.internal_service.InternalSendCollectionBulkAddProductsExportCompleteEmailRequest.DownloadFile
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunkTable
import com.faire.catalogs.bulk_products.file_stores.FakeBrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsExportJob
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsPartitionJob
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PRODUCT_NAMES = listOf("Candle A", "Candle B", "Candle C")
private const val PRODUCTS_SHEET_INDEX = 1

private object CollectionBulkAddProductsExportTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<BrandExportedCatalogFileStore>().to<FakeBrandExportedCatalogFileStore>()
                        bindSet<ResettableFake> { to<FakeBrandExportedCatalogFileStore>() }
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class CollectionBulkAddProductsExportTest {
    @MiskTestModule
    private val module = CollectionBulkAddProductsExportTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    @Inject
    private lateinit var brandExportedCatalogFileStore: FakeBrandExportedCatalogFileStore

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        productTokens = PRODUCT_NAMES.reversed().map { name ->
            productBuilderProvider.get().setName(name).setTaxonomyType("Candles").setBrandCode("SKU-$name").build(brand)
                .token!!.toToken()
        }
        productBuilderProvider.get().setName("Draft Candle").setBrandCode("SKU-Draft").setLifecycleState(DRAFT).build(brand)
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE, 1)
        clock.setNow(DateTime(2026, 12, 2, 12, 0, DateTimeZone.UTC))
    }

    @Test
    @RunJobs
    fun `each partition is written to its own workbook and every file is emailed together`() {
        val batchOperationToken = startExport()

        val chunks = findChunks(batchOperationToken)
        assertThat(chunks.map { it.itemToken }).containsExactly(
            "collection-bulk-add-products::2026-12-02::0",
            "collection-bulk-add-products::2026-12-02::1",
            "collection-bulk-add-products::2026-12-02::2",
        )
        assertThat(chunks.map { it.errorMessage }).containsOnlyNulls()
        for ((chunk, productName) in chunks.zip(PRODUCT_NAMES)) {
            val workbook = readWorkbook(chunk.documentId)
            assertThat(workbook.sheetNames).containsExactly("Instructions", "Products", "Template")
            assertThat(workbook.productRows.drop(1)).containsExactly(
                listOf("sku", "product_name", "product_type", "tags"),
                listOf("SKU-$productName", productName, "Candles", ""),
            )
        }

        val request = internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.single()
        assertThat(request.userToken).isEqualTo(brandUser.userToken.id)
        assertThat(request.downloadFiles).containsExactly(
            downloadFile(chunkNumber = 0, downloadUrl = chunkDownloadUrl(batchOperationToken, 0)),
            downloadFile(chunkNumber = 1, downloadUrl = chunkDownloadUrl(batchOperationToken, 1)),
            downloadFile(chunkNumber = 2, downloadUrl = chunkDownloadUrl(batchOperationToken, 2)),
        )
    }

    @Test
    fun `jobs are aborted early and one email is sent if one job fails`() {
        val batchOperationToken = startExport()
        jobPublisher.processJobsOfType<CollectionBulkAddProductsPartitionJob>()

        val jobs = jobPublisher.publishedJobs<CollectionBulkAddProductsExportJob>().toMutableList()
        assertThat(jobs).hasSize(PRODUCT_NAMES.size)
        jobPublisher.runJobs(true)
        jobPublisher.publish(jobs.removeFirst())

        brandExportedCatalogFileStore.failNextUpload()
        jobPublisher.publish(jobs.removeFirst())

        assertThat(findChunks(batchOperationToken).map { it.errorMessage == null }).containsExactly(true, false, false)
        val request = internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.single()
        assertThat(request.downloadFiles).containsExactly(
            downloadFile(chunkNumber = 0, downloadUrl = chunkDownloadUrl(batchOperationToken, 0)),
            downloadFile(chunkNumber = 1, downloadUrl = null),
            downloadFile(chunkNumber = 2, downloadUrl = null),
        )
        internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.clear()

        jobPublisher.publishInBatch(jobs)
        assertThat(findChunks(batchOperationToken).map { it.errorMessage == null }).containsExactly(true, false, false)
        assertThat(internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests).isEmpty()

        assertThat(TestErrorAppender.takeLastMessage()).contains("Could not upload 2026/12/02/$batchOperationToken/1")
    }

    @Test
    fun `one failure email is sent if no products are left to export when the jobs run`() {
        val batchOperationToken = startExport()
        for (productToken in productTokens) {
            productLifecycleStateManager.unpublish(productToken)
        }
        jobPublisher.processJobsOfType<CollectionBulkAddProductsPartitionJob>()

        assertThat(jobPublisher.publishedJobs<CollectionBulkAddProductsExportJob>()).isEmpty()
        assertThat(findChunks(batchOperationToken).map { it.errorMessage == null }).containsExactly(false)
        val request = internalBulkImportExportEmailServiceApi.collectionBulkAddProductsExportCompleteRequests.single()
        assertThat(request.downloadFiles).containsExactly(
            DownloadFile(
                fileName = "faire-products-2026-12-02-0.xlsx",
                downloadUrl = null,
                firstProductName = "",
                lastProductName = "",
            ),
        )
    }

    private fun startExport(): Token<BATCH_OPERATION> {
        val batchOperationToken = transactor.callPrimary { session ->
            batchOperationFactory.create(session, brandUser.userToken).token
        }
        jobPublisher.publish(CollectionBulkAddProductsPartitionJob(brand.token, batchOperationToken))
        return batchOperationToken
    }

    private fun findChunks(batchOperationToken: Token<BATCH_OPERATION>): List<ChunkData> {
        return transactor.callPrimaryReadOnly { session ->
            val batchOperationItemsByToken = BatchOperationQueries.findByToken(session, batchOperationToken).items
                .associateBy { it.itemToken }
            session.createYawnCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
                addEq(chunks.batchOperationToken, batchOperationToken)
                orderAsc(chunks.chunkNumber)
            }.list().map { dbBulkProductExportChunk ->
                ChunkData(
                    itemToken = dbBulkProductExportChunk.batchOperationItemToken,
                    documentId = dbBulkProductExportChunk.documentId,
                    errorMessage = batchOperationItemsByToken
                        .getValue(dbBulkProductExportChunk.batchOperationItemToken).errorMessage,
                )
            }
        }
    }

    private fun downloadFile(chunkNumber: Int, downloadUrl: String?): DownloadFile {
        return DownloadFile(
            fileName = "faire-products-2026-12-02-$chunkNumber.xlsx",
            downloadUrl = downloadUrl,
            firstProductName = PRODUCT_NAMES[chunkNumber],
            lastProductName = PRODUCT_NAMES[chunkNumber],
        )
    }

    private fun chunkDownloadUrl(batchOperationToken: Token<BATCH_OPERATION>, chunkNumber: Int): String {
        return "https://www.faire.com/api/catalogs/brand/${brand.token}/bulk-products/export/$batchOperationToken/$chunkNumber"
    }

    private fun readWorkbook(documentId: String): Workbook {
        val inputStream = checkNotNull(s3Client.getInputStream(brandExportedCatalogFileStore.getBucketName(), documentId))
        return XSSFWorkbook(inputStream).use { workbook ->
            val formatter = DataFormatter()
            Workbook(
                sheetNames = workbook.map { it.sheetName },
                productRows = workbook.getSheetAt(PRODUCTS_SHEET_INDEX).map { row ->
                    (0 until row.lastCellNum).map { formatter.formatCellValue(row.getCell(it)) }
                },
            )
        }
    }

    private data class ChunkData(
        val itemToken: String,
        val documentId: String,
        val errorMessage: String?,
    )

    private data class Workbook(
        val sheetNames: List<String>,
        val productRows: List<List<String>>,
    )
}
