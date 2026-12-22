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
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.settings.Settings
import com.faire.users.InternalUserIdentityClient
import com.google.inject.Provider
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RUN_DOCUMENT_ID = "workato-outcome-doc.xlsx"
private const val PRODUCTS_CREATED_COUNT = 4L
private const val PRODUCTS_UPDATED_COUNT = 2L
private const val PRODUCTS_WITH_ERRORS_COUNT = 1L

private object RealBrandBulkProductServiceWorkatoImportRunOutcomeTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceWorkatoImportRunOutcomeTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceWorkatoImportRunOutcomeTestModule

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
    fun `robot-created bulk uploader run returns outcome`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedRobotRun(brandToken = brandToken, mode = DRY_RUN, status = PENDING)

        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = dbRun,
                productsCreatedCount = PRODUCTS_CREATED_COUNT,
                productsDraftCreatedCount = 0L,
                productsUpdatedCount = PRODUCTS_UPDATED_COUNT,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = PRODUCTS_WITH_ERRORS_COUNT,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = true,
            )
        }

        val outcome = service.getWorkatoImportRunOutcome(brandToken, runToken)

        with(outcome!!) {
            assertThat(resolvedMode).isEqualTo(DRY_RUN)
            assertThat(importStatus).isEqualTo(PENDING)
            assertThat(hasPersistedOverview).isTrue()
            assertThat(fileIsInvalid).isTrue()
            assertThat(productsWithErrorsCount).isEqualTo(PRODUCTS_WITH_ERRORS_COUNT)
            assertThat(productsCreatedCount).isEqualTo(PRODUCTS_CREATED_COUNT)
            assertThat(productsUpdatedCount).isEqualTo(PRODUCTS_UPDATED_COUNT)
        }
    }

    @Test
    fun `run from another brand returns null`() {
        val brandToken = brandBuilderProvider.get().build().token
        val otherBrandToken = brandBuilderProvider.get().build().token
        val runToken = seedRobotRun(brandToken = otherBrandToken, mode = DRY_RUN, status = PENDING)

        assertThat(service.getWorkatoImportRunOutcome(brandToken, runToken)).isNull()
    }

    @Test
    fun `run from another user returns null`() {
        val brandToken = brandBuilderProvider.get().build().token
        val otherUserToken = Token.generate<USER>()
        val runToken = seedRun(
            brandToken = brandToken,
            userToken = otherUserToken,
            mode = DRY_RUN,
            status = PENDING,
        )

        assertThat(service.getWorkatoImportRunOutcome(brandToken, runToken)).isNull()
    }

    @Test
    fun `robot-created run of another type returns null`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedRobotRun(
            brandToken = brandToken,
            mode = DRY_RUN,
            status = PENDING,
            type = VALIDATION_ONLY,
        )

        assertThat(service.getWorkatoImportRunOutcome(brandToken, runToken)).isNull()
    }

    @Test
    fun `dry-run pass reports PENDING`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedRobotRun(brandToken = brandToken, mode = DRY_RUN, status = PENDING)

        val outcome = service.getWorkatoImportRunOutcome(brandToken, runToken)

        with(outcome!!) {
            assertThat(resolvedMode).isEqualTo(DRY_RUN)
            assertThat(importStatus).isEqualTo(PENDING)
            assertThat(hasPersistedOverview).isFalse()
            assertThat(fileIsInvalid).isNull()
            assertThat(productsWithErrorsCount).isNull()
            assertThat(productsCreatedCount).isNull()
            assertThat(productsUpdatedCount).isNull()
        }
    }

    @Test
    fun `finished commit reports COMPLETE`() {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = seedRobotRun(brandToken = brandToken, mode = COMMIT, status = COMPLETE)

        val outcome = service.getWorkatoImportRunOutcome(brandToken, runToken)

        with(outcome!!) {
            assertThat(resolvedMode).isEqualTo(COMMIT)
            assertThat(importStatus).isEqualTo(COMPLETE)
            assertThat(hasPersistedOverview).isFalse()
        }
    }

    private fun seedRobotRun(
        brandToken: Token<BRAND>,
        mode: Mode,
        status: ImportStatus,
        type: ImportType = BULK_UPLOADER,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val robotUserToken = internalUserIdentityClient.robotUserToken
        return seedRun(
            brandToken = brandToken,
            userToken = robotUserToken,
            mode = mode,
            status = status,
            type = type,
        )
    }

    private fun seedRun(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        mode: Mode,
        status: ImportStatus,
        type: ImportType = BULK_UPLOADER,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            val batchOp = dbBatchOperationFactory.create(session, userToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = RUN_DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = type,
                batchOperationToken = batchOp.token,
                mode = mode,
            )
            if (status != PENDING) {
                dbRun.status = status
                session.update(dbRun)
            }
        }
        return runToken
    }
}
