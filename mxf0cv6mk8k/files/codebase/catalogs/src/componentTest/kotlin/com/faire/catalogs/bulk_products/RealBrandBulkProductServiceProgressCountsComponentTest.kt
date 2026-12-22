package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.settings.Settings
import com.faire.users.InternalUserIdentityClient
import com.google.inject.Provider
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RUN_DOCUMENT_ID = "progress-counts-doc.xlsx"
private const val PRODUCTS_TO_PROCESS_COUNT = 3
private const val PRODUCTS_PROCESSED_COUNT = 1
private const val PRODUCTS_WITH_ERRORS_COUNT = 1L

private object RealBrandBulkProductServiceProgressCountsComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceProgressCountsComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceProgressCountsComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory

    @Inject
    private lateinit var internalUserIdentityClient: InternalUserIdentityClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private val service by lazy {
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            wireAdapter = wireAdapter,
            clock = clock,
            settings = settings,
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            jobPublisher = mockk(relaxed = true),
            brandBulkProductsFileStore = mockk(relaxed = true),
            brandBulkProductImageFileStore = mockk(relaxed = true),
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = mockk(relaxed = true),
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = internalUserIdentityClient,
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `run details report processed and total products while the run is in progress`() {
        val (brandToken, runToken) = seedRun(
            status = IN_PROGRESS,
            productsToProcessCount = PRODUCTS_TO_PROCESS_COUNT.toLong(),
            completedChunkCount = PRODUCTS_PROCESSED_COUNT,
        )

        val runOverview = getRunOverview(brandToken, runToken)

        assertThat(runOverview.productsToProcessCount).isEqualTo(PRODUCTS_TO_PROCESS_COUNT.toLong())
        assertThat(runOverview.productsProcessedCount).isEqualTo(PRODUCTS_PROCESSED_COUNT.toLong())
    }

    @Test
    fun `run details report only the completed products for a complete run that stopped early`() {
        val (brandToken, runToken) = seedRun(
            status = COMPLETE,
            productsToProcessCount = PRODUCTS_TO_PROCESS_COUNT.toLong(),
            completedChunkCount = PRODUCTS_PROCESSED_COUNT,
        )
        seedPersistedOverview(runToken)

        val runOverview = getRunOverview(brandToken, runToken)

        assertThat(runOverview.productsWithErrorsCount).isEqualTo(PRODUCTS_WITH_ERRORS_COUNT)
        assertThat(runOverview.productsToProcessCount).isEqualTo(PRODUCTS_TO_PROCESS_COUNT.toLong())
        assertThat(runOverview.productsProcessedCount).isEqualTo(PRODUCTS_PROCESSED_COUNT.toLong())
    }

    @Test
    fun `run details leave progress counts unset before the sheet is chunked`() {
        val (brandToken, runToken) = seedRun(
            status = IN_PROGRESS,
            productsToProcessCount = null,
            completedChunkCount = 0,
        )

        val runOverview = getRunOverview(brandToken, runToken)

        assertThat(runOverview.productsToProcessCount).isNull()
        assertThat(runOverview.productsProcessedCount).isNull()
    }

    @Test
    fun `run details leave progress counts unset while the run is waiting to be processed`() {
        val (brandToken, runToken) = seedRun(
            status = SUBMITTED,
            productsToProcessCount = PRODUCTS_TO_PROCESS_COUNT.toLong(),
            completedChunkCount = 0,
        )

        val runOverview = getRunOverview(brandToken, runToken)

        assertThat(runOverview.productsToProcessCount).isNull()
        assertThat(runOverview.productsProcessedCount).isNull()
    }

    private fun seedRun(
        status: ImportStatus,
        productsToProcessCount: Long?,
        completedChunkCount: Int,
    ): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate()

        transactor.callPrimary { session ->
            val dbBatchOperation = dbBatchOperationFactory.create(
                session = session,
                userToken = userToken,
                itemTokens = (0 until PRODUCTS_TO_PROCESS_COUNT).mapToSet { "chunk-$it" },
            )
            dbBatchOperation.items.take(completedChunkCount).forEach { dbBatchOperationItem ->
                dbBatchOperationItem.complete(clock, "https://example.org/chunk".toHttpUrl())
                session.update(dbBatchOperationItem)
            }
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                brandToken = brandToken,
                documentId = RUN_DOCUMENT_ID,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperation.token,
            )
            dbRun.status = status
            dbRun.productsToProcessCount = productsToProcessCount
            session.update(dbRun)
        }

        return brandToken to runToken
    }

    private fun seedPersistedOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken),
                productsCreatedCount = 0L,
                productsDraftCreatedCount = 0L,
                productsUpdatedCount = 0L,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = PRODUCTS_WITH_ERRORS_COUNT,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = false,
            )
        }
    }

    private fun getRunOverview(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): BulkProductImportRunOverview = service.getBulkProductImportRunDetails(brandToken, runToken).runOverview!!
}
