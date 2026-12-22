package com.faire.catalogs.bulk_products

import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.SHOPIFY_LINESHEET
import com.faire.settings.Settings
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit.SECONDS

private const val CONCURRENT_UPLOAD_COUNT = 10
private const val SEQUENTIAL_UPLOAD_COUNT = 3
private const val WAIT_TIMEOUT_SECONDS = 30L
private const val RUN_DOCUMENT_ID = "test/doc.csv"
private const val RUNS_TABLE = "bulk_product_import_runs"
private const val UPLOADED_IMAGE_COUNT_FIELD = "uploadedImageCount"

private data class RunState(val uploadedImageCount: Long, val status: ImportStatus, val version: Long)

private data class StoredKey(
    val brandToken: Token<BRAND>,
    val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    val key: String,
)

private object RealBrandBulkProductServiceSaveImageComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceSaveImageComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceSaveImageComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var entityChangeLogKinesisRecorder: EntityChangeLogKinesisRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var gson: Gson

    private val savedKeys = CopyOnWriteArrayList<String>()

    private val deletedKeys = CopyOnWriteArrayList<StoredKey>()

    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore = mockk {
        every { save(any(), any(), any(), any()) } answers {
            savedKeys += thirdArg<String>()
            SaveImageResult.Success(thirdArg())
        }
        every { delete(any(), any(), any()) } answers { deletedKeys += StoredKey(firstArg(), secondArg(), thirdArg()) }
    }

    private val service by lazy {
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = mockk(relaxed = true),
            wireAdapter = mockk(relaxed = true),
            clock = clock,
            brandBulkProductsFileStore = mockk(relaxed = true),
            brandBulkProductImageFileStore = brandBulkProductImageFileStore,
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = mockk(relaxed = true),
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `parallel photo uploads and the mapper's move to SUBMITTED wait for each other and all land`() {
        val (brandToken, runToken) = seedMappingRun()
        val seededVersion = findRunState(runToken).version
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(CONCURRENT_UPLOAD_COUNT + 1)

        try {
            val uploads = List(CONCURRENT_UPLOAD_COUNT) { index ->
                executor.submit<SaveImageResult> {
                    start.await(WAIT_TIMEOUT_SECONDS, SECONDS)
                    saveImage(brandToken, runToken, "photo-$index.jpg")
                }
            }
            val mapper = executor.submit {
                start.await(WAIT_TIMEOUT_SECONDS, SECONDS)
                transactor.callPrimary { session ->
                    val dbRun = CatalogsBulkProductImportRunQueries.findByTokenForUpdate(session, runToken)
                    dbRun.status = SUBMITTED
                    session.update(dbRun)
                }
            }
            start.countDown()
            for (task in uploads + listOf<Future<*>>(mapper)) {
                task.get(WAIT_TIMEOUT_SECONDS, SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }

        assertThat(findRunState(runToken)).isEqualTo(
            RunState(
                uploadedImageCount = CONCURRENT_UPLOAD_COUNT.toLong(),
                status = SUBMITTED,
                version = seededVersion + CONCURRENT_UPLOAD_COUNT + 1,
            ),
        )
    }

    /**
     * The status save reads the run without a lock on its first attempt and lets an upload commit before saving, so
     * the database rejects its write and the transactor's retry reloads the run.
     */
    @Test
    fun `a status save that loaded the run before an upload committed keeps the upload's count`() {
        val (brandToken, runToken) = seedMappingRun()
        val executor = Executors.newSingleThreadExecutor()
        var attempts = 0

        try {
            transactor.callPrimary { session ->
                attempts++
                val dbRun = if (attempts == 1) {
                    val staleRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
                    executor.submit { saveImage(brandToken, runToken, "photo.jpg") }.get(WAIT_TIMEOUT_SECONDS, SECONDS)
                    staleRun
                } else {
                    CatalogsBulkProductImportRunQueries.findByTokenForUpdate(session, runToken)
                }
                dbRun.status = SUBMITTED
                session.update(dbRun)
            }
        } finally {
            executor.shutdownNow()
        }

        with(findRunState(runToken)) {
            assertThat(status).isEqualTo(SUBMITTED)
            assertThat(uploadedImageCount).isEqualTo(1L)
        }
    }

    @Test
    fun `saving a photo with another brand's token is not found, stores nothing and leaves the run alone`() {
        val (_, runToken) = seedMappingRun()
        val seededState = findRunState(runToken)
        val otherBrandToken = brandBuilderProvider.get().build().token

        assertThatThrownBy { saveImage(otherBrandToken, runToken, "photo.jpg") }.isNotFound()

        assertThat(findRunState(runToken)).isEqualTo(seededState)
        assertThat(savedKeys).isEmpty()
    }

    @Test
    fun `saving a photo for a run that does not exist is not found and stores nothing`() {
        val (brandToken, _) = seedMappingRun()

        assertThatThrownBy { saveImage(brandToken, Token.generate(), "photo.jpg") }.isNotFound()

        assertThat(savedKeys).isEmpty()
    }

    @Test
    fun `deleting a photo with another brand's token is not found and deletes nothing`() {
        val (_, runToken) = seedMappingRun()
        val otherBrandToken = brandBuilderProvider.get().build().token

        assertThatThrownBy { service.deleteImage(otherBrandToken, runToken, "photo.jpg") }.isNotFound()

        assertThat(deletedKeys).isEmpty()
    }

    @Test
    fun `deleting a photo from the brand's own run deletes its normalized key`() {
        val (brandToken, runToken) = seedMappingRun()

        service.deleteImage(brandToken, runToken, "My Photo.JPG")

        assertThat(deletedKeys).containsExactly(StoredKey(brandToken, runToken, "my_photo.jpg"))
    }

    @Test
    fun `each saved photo bumps the run's version and reaches the entity change log`() {
        val (brandToken, runToken) = seedMappingRun()
        val seededVersion = findRunState(runToken).version
        popUploadedImageCountChanges()

        repeat(SEQUENTIAL_UPLOAD_COUNT) { index -> saveImage(brandToken, runToken, "photo-$index.jpg") }

        assertThat(findRunState(runToken).version).isEqualTo(seededVersion + SEQUENTIAL_UPLOAD_COUNT)
        val changes = popUploadedImageCountChanges()
        assertThat(changes.map { it.get("new_value").asString }).containsExactly("1", "2", "3")
        assertThat(changes.map { it.get("entity_version").asLong })
            .containsExactly(seededVersion + 1, seededVersion + 2, seededVersion + 3)
    }

    private fun popUploadedImageCountChanges(): List<JsonObject> {
        val recorder = entityChangeLogKinesisRecorder as BatchedKinesisFirehoseRecorder<*>
        recorder.flush().get(WAIT_TIMEOUT_SECONDS, SECONDS)
        return kinesisFirehoseClient.popRecords(recorder.getDeliveryStreamName())
            .map { record -> gson.toJsonTree(record).asJsonObject }
            .filter { record ->
                record.get("table_name").asString == RUNS_TABLE &&
                    record.get("column_name").asString == UPLOADED_IMAGE_COUNT_FIELD
            }
    }

    private fun saveImage(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
    ): SaveImageResult {
        return service.saveImage(brandToken, runToken, fileName, ByteArray(0).inputStream())
    }

    private fun seedMappingRun(): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                brandToken = brandToken,
                documentId = RUN_DOCUMENT_ID,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperationFactory.create(session, userToken).token,
                linesheetType = SHOPIFY_LINESHEET,
            ).status = MAPPING
        }
        return brandToken to runToken
    }

    private fun findRunState(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): RunState {
        return transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            RunState(uploadedImageCount = dbRun.uploadedImageCount, status = dbRun.status, version = dbRun.version)
        }
    }
}
